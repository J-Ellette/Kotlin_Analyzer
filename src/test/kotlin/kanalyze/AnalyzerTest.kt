package kanalyze

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AnalyzerTest {
    @Test
    fun `catalog has unique stable rules across five categories`() {
        assertTrue(RuleCatalog.rules.size >= 50)
        assertEquals(RuleCatalog.rules.size, RuleCatalog.rules.map { it.id }.toSet().size)
        assertEquals(5, RuleCatalog.rules.map { it.category }.toSet().size)
    }

    @Test
    fun `fast analyzer reports findings with deterministic ordering and partial confidence`() {
        val root = Files.createTempDirectory("kanalyze-test")
        try {
            val source = root.resolve("src/main/kotlin/Sample.kt")
            Files.createDirectories(source.parent)
            Files.writeString(source, """
                class Sample {
                    fun load(user: User?) {
                        val name = user!!.name
                        GlobalScope.launch { work() }
                    }
                }
            """.trimIndent())

            val result = Analyzer().analyze(
                root, root.toString(), CliOptions(root.toString(), requestedDepth = "fast"),
                AnalyzerConfig(), remote = false
            )

            assertEquals(listOf("KA-COR-001", "KA-NULL-001"),
                result.findings.map { it.rule.id }.sorted())
            assertTrue(result.scores.first { it.category == Category.NULL_SAFETY }.partialConfidence)
            assertEquals("fast", result.depth)
            assertTrue(result.overallScore < 100.0)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun `valid inline suppression with reason removes its finding`() {
        val root = Files.createTempDirectory("kanalyze-test")
        try {
            val source = root.resolve("Sample.kt")
            Files.writeString(source, """
                fun load(user: User?) {
                    @Suppress("KA-NULL-001") // Legacy API guarantees a non-null value.
                    val name = user!!.name
                }
            """.trimIndent())

            val result = Analyzer().analyze(
                root, root.toString(), CliOptions(root.toString(), requestedDepth = "fast"),
                AnalyzerConfig(), remote = false
            )

            assertFalse(result.findings.any { it.rule.id == "KA-NULL-001" })
            assertFalse(result.findings.any { it.rule.id == "KA-SUPPRESS-001" })
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun `configuration disables rules and overrides severity`() {
        val root = Files.createTempDirectory("kanalyze-test")
        try {
            Files.writeString(root.resolve("kanalyze.yml"), """
                skipTests: true
                rules:
                  KA-NULL-001:
                    enabled: false
                  KA-IDIOM-002:
                    severity: critical
                  KA-STRUCT-001:
                    threshold: 1
            """.trimIndent())
            Files.writeString(root.resolve("Sample.kt"), """
                fun title(user: User?) {
                    var name = "Ada"
                    println(user!!.name)
                }
            """.trimIndent())

            val result = Analyzer().analyze(
                root, root.toString(), CliOptions(root.toString(), requestedDepth = "fast"),
                ConfigLoader.load(root.resolve("kanalyze.yml")), remote = false
            )

            assertFalse(result.findings.any { it.rule.id == "KA-NULL-001" })
            assertEquals(Severity.CRITICAL, result.findings.single { it.rule.id == "KA-IDIOM-002" }.rule.severity)
            assertTrue(result.findings.any { it.rule.id == "KA-STRUCT-001" })
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun `deep request falls back to fast analysis with skipped-rule notes`() {
        val root = Files.createTempDirectory("kanalyze-test")
        try {
            val result = Analyzer().analyze(
                root, root.toString(), CliOptions(root.toString(), requestedDepth = "deep"),
                AnalyzerConfig(), remote = false
            )

            assertEquals("fast", result.depth)
            assertTrue(result.skippedRules.isNotEmpty())
            assertTrue(result.notes.any { it.contains("Deep type-resolved analysis is not available") })
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun `suppression without same-line reason is reported and does not hide the finding`() {
        val root = Files.createTempDirectory("kanalyze-test")
        try {
            Files.writeString(root.resolve("Sample.kt"), """
                fun load(user: User?) {
                    @Suppress("KA-NULL-001")
                    val name = user!!.name
                }
            """.trimIndent())

            val result = Analyzer().analyze(
                root, root.toString(), CliOptions(root.toString(), requestedDepth = "fast"),
                AnalyzerConfig(), remote = false
            )

            assertTrue(result.findings.any { it.rule.id == "KA-SUPPRESS-001" })
            assertTrue(result.findings.any { it.rule.id == "KA-NULL-001" })
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun `context detection reads Gradle Kotlin version and structure detects deep nesting`() {
        val root = Files.createTempDirectory("kanalyze-test")
        try {
            Files.writeString(root.resolve("build.gradle.kts"), """plugins { kotlin("jvm") version "2.2.20" }""")
            Files.writeString(root.resolve("Nested.kt"), """
                fun nested(flag: Boolean) {
                    if (flag) {
                        if (flag) {
                            if (flag) {
                                if (flag) {
                                    if (flag) {
                                        work()
                                    }
                                }
                            }
                        }
                    }
                }
            """.trimIndent())

            val result = Analyzer().analyze(
                root, root.toString(), CliOptions(root.toString(), requestedDepth = "fast"),
                AnalyzerConfig(), remote = false
            )

            assertEquals("2.2.20", result.context.kotlinVersion)
            assertTrue(result.findings.any { it.rule.id == "KA-STRUCT-003" })
        } finally {
            root.toFile().deleteRecursively()
        }
    }
}

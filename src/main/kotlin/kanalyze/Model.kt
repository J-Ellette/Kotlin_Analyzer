package kanalyze

import java.nio.file.Path

enum class Category(val label: String, val key: String) {
    IDIOMATIC("Idiomatic Kotlin", "idiomatic"),
    NULL_SAFETY("Null safety", "nullSafety"),
    COROUTINES("Coroutines", "coroutines"),
    STRUCTURE("Structure", "structure"),
    ANDROID_COMPOSE("Android/Compose", "androidCompose")
}

enum class Severity(val points: Int) {
    INFO(0), MINOR(1), MAJOR(3), CRITICAL(8);

    companion object {
        fun parse(value: String): Severity =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) }
                ?: throw IllegalArgumentException("Invalid severity '$value'. Use info, minor, major or critical.")
    }
}

enum class Effort { TRIVIAL, SMALL, REFACTOR }
enum class Requirement { FAST, DEEP }

data class Rule(
    val id: String,
    val title: String,
    val category: Category,
    val severity: Severity,
    val source: String,
    val requires: Requirement,
    val effort: Effort,
    val pattern: Regex?,
    val message: String,
    val why: String,
    val before: String,
    val after: String,
    val steps: List<String>,
    val references: List<String>,
    val autoFixable: Boolean = false
)

data class Finding(
    val file: String,
    val line: Int,
    val rule: Rule,
    val message: String,
    val symbol: String
)

data class Suppression(
    val file: String,
    val line: Int,
    val ruleId: String,
    val reason: String,
    val valid: Boolean
)

data class CategoryScore(
    val category: Category,
    val score: Double,
    val grade: String,
    val findingCount: Int,
    val partialConfidence: Boolean,
    val deductions: Map<String, Int>
)

data class ProjectContext(
    val type: String,
    val kotlinVersion: String?,
    val isAndroidOrCompose: Boolean
)

data class AnalysisResult(
    val target: String,
    val mode: String,
    val depth: String,
    val context: ProjectContext,
    val sourceFiles: Int,
    val codeLines: Int,
    val findings: List<Finding>,
    val suppressions: List<Suppression>,
    val scores: List<CategoryScore>,
    val overallScore: Double,
    val overallGrade: String,
    val skippedRules: List<String>,
    val notes: List<String>,
    val generatedAt: String
)

data class CliOptions(
    val target: String,
    val ref: String? = null,
    val mode: String? = null,
    val requestedDepth: String? = null,
    val trustBuild: Boolean = false,
    val include: List<String> = emptyList(),
    val exclude: List<String> = emptyList(),
    val skipTests: Boolean? = null,
    val configPath: String? = null,
    val formats: Set<String> = setOf("terminal"),
    val outputDirectory: Path? = null
)

data class AnalyzerConfig(
    val projectType: String? = null,
    val depth: String? = null,
    val mode: String? = null,
    val exclude: List<String> = emptyList(),
    val skipTests: Boolean = false,
    val weights: Map<String, Double> = emptyMap(),
    val ruleEnabled: Map<String, Boolean> = emptyMap(),
    val ruleSeverity: Map<String, Severity> = emptyMap(),
    val ruleThreshold: Map<String, Int> = emptyMap()
)

class CliException(message: String) : RuntimeException(message)

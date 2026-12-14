package kanalyze

import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.Locale

class Analyzer {
    fun analyze(root: Path, target: String, options: CliOptions, config: AnalyzerConfig, remote: Boolean): AnalysisResult {
        val requestedDepth = options.requestedDepth ?: config.depth ?: if (remote) "fast" else "deep"
        if (requestedDepth !in setOf("fast", "deep")) {
            throw CliException("Invalid analysis depth '$requestedDepth'. Use --deep or --fast.")
        }
        val mode = options.mode ?: config.mode ?: "learn"
        if (mode !in setOf("learn", "audit")) throw CliException("Invalid mode '$mode'. Use learn or audit.")

        val files = findKotlinFiles(root, options, config)
        val fileContents = files.associateWith { Files.readString(it) }
        val contextFromFiles = detectContext(root, config.projectType, fileContents.values.joinToString("\n"))
        val totalLines = fileContents.values.sumOf { codeLineCount(it) }.coerceAtLeast(1)
        val skippedRules = mutableListOf<String>()
        val skippedDeepRules = RuleCatalog.rules.filter { it.requires == Requirement.DEEP }
        skippedDeepRules.forEach { skippedRules += it.id }
        val notes = mutableListOf<String>()
        if (requestedDepth == "deep") {
            notes += "Deep type-resolved analysis is not available in this build; using fast syntax analysis."
            notes += "${skippedDeepRules.size} type-dependent rules were skipped."
        }
        if (files.isEmpty()) notes += "No Kotlin source files matched the configured include/exclude filters."
        val suppressions = mutableListOf<Suppression>()

        val effectiveRules = RuleCatalog.rules.mapNotNull { rule ->
            if (config.ruleEnabled[rule.id] == false) return@mapNotNull null
            if (rule.requires == Requirement.DEEP) return@mapNotNull null
            val overriddenSeverity = config.ruleSeverity[rule.id] ?: rule.severity
            if (overriddenSeverity == rule.severity) rule else rule.copy(severity = overriddenSeverity)
        }
        val findings = buildList {
            fileContents.forEach { (file, content) ->
                val relative = root.relativize(file).toString().replace('\\', '/')
                val lines = content.lines()
                val uncommentedLines = stripComments(content)
                val suppressedAt = mutableMapOf<Int, Set<String>>()
                val invalidSuppressions = mutableListOf<Pair<Int, String>>()
                val annotation = Regex("""@Suppress\s*\(([^)]*)\)""")
                val ruleId = Regex("""["'](KA-[A-Z]+-\d{3})["']""")
                lines.forEachIndexed { annotationIndex, sourceLine ->
                    if ("@Suppress" !in maskQuotedText(uncommentedLines[annotationIndex])) return@forEachIndexed
                    val match = annotation.find(uncommentedLines[annotationIndex]) ?: return@forEachIndexed
                    val ids = ruleId.findAll(match.groupValues[1]).map { it.groupValues[1] }.toSet()
                    if (ids.isEmpty()) return@forEachIndexed
                    val reason = sourceLine.substringAfter("//", "").trim()
                    ids.forEach { suppressions += Suppression(relative, annotationIndex + 1, it, reason, reason.isNotEmpty()) }
                    if (reason.isEmpty()) {
                        invalidSuppressions += annotationIndex to ids.first()
                        return@forEachIndexed
                    }
                    val declarationIndex = if (sourceLine.substring(match.range.last + 1).substringBefore("//").isNotBlank()) {
                        annotationIndex
                    } else {
                        (annotationIndex + 1 until lines.size).firstOrNull { lines[it].isNotBlank() } ?: return@forEachIndexed
                    }
                    var endIndex = declarationIndex
                    var depth = 0
                    var opened = false
                    for (lineIndex in declarationIndex until lines.size) {
                        val declarationLine = uncommentedLines[lineIndex]
                        depth += declarationLine.count { it == '{' } - declarationLine.count { it == '}' }
                        opened = opened || declarationLine.contains('{')
                        endIndex = lineIndex
                        if (opened && depth <= 0) break
                        if (!opened && lineIndex > declarationIndex) break
                    }
                    for (lineIndex in declarationIndex..endIndex) {
                        suppressedAt[lineIndex] = suppressedAt[lineIndex].orEmpty() + ids
                    }
                }
                invalidSuppressions.forEach { (lineIndex, id) ->
                    add(Finding(relative, lineIndex + 1, suppressionRule(),
                        "Suppression $id has no reason comment", id))
                }
                lines.forEachIndexed { index, original ->
                    val code = maskQuotedText(uncommentedLines[index]).trim()
                    if (code.isBlank()) return@forEachIndexed
                    val suppressedIds = suppressedAt[index].orEmpty()
                    for (rule in effectiveRules) {
                        if (rule.id in suppressedIds) continue
                        val regex = rule.pattern
                        if (regex != null) {
                            val ruleInput = if (rule.id in setOf("KA-IDIOM-009", "KA-IDIOM-010")) {
                                uncommentedLines[index].trim()
                            } else code
                            val match = regex.find(ruleInput) ?: continue
                            val symbol = match.groupValues.getOrNull(1)?.takeIf { it.isNotBlank() }
                                ?: code.take(60).trim()
                            add(Finding(relative, index + 1, rule, rule.message.replace("{symbol}", symbol), symbol))
                        }
                    }
                }
                addAll(structureFindings(relative, content, config))
            }
        }.mapNotNull { finding ->
            if (config.ruleEnabled[finding.rule.id] == false) return@mapNotNull null
            val severity = config.ruleSeverity[finding.rule.id] ?: finding.rule.severity
            if (severity == finding.rule.severity) finding else finding.copy(rule = finding.rule.copy(severity = severity))
        }.distinctBy { listOf(it.file, it.line, it.rule.id) }
            .sortedWith(compareBy<Finding>({ it.file.lowercase(Locale.ROOT) }, { it.line }, { it.rule.id }))

        val categories = Category.entries.filter { it != Category.ANDROID_COMPOSE || contextFromFiles.isAndroidOrCompose }
        val weights = defaultWeights(contextFromFiles.type) + config.weights
        val scores = categories.map { category ->
            val categoryFindings = findings.filter { it.rule.category == category }
            val weightedPoints = categoryFindings.sumOf { it.rule.severity.points }
            val density = weightedPoints / (totalLines / 1000.0)
            val k = categoryDecay[category] ?: 0.3
            val score = (100.0 * kotlin.math.exp(-k * density)).coerceIn(0.0, 100.0)
            val deductions = categoryFindings.groupBy { it.rule.id }
                .mapValues { (_, entries) -> entries.sumOf { it.rule.severity.points } }
                .toSortedMap()
            CategoryScore(category, score, grade(score), categoryFindings.size,
                category in setOf(Category.NULL_SAFETY, Category.COROUTINES, Category.ANDROID_COMPOSE),
                deductions)
        }
        val totalWeight = scores.sumOf { weights[it.category.key] ?: 1.0 }.takeIf { it > 0.0 } ?: 1.0
        val overall = scores.sumOf { it.score * (weights[it.category.key] ?: 1.0) } / totalWeight
        return AnalysisResult(
            target, mode, "fast", contextFromFiles, files.size, totalLines, findings,
            suppressions.sortedWith(compareBy({ it.file }, { it.line }, { it.ruleId })), scores,
            overall, grade(overall), skippedRules, notes, Instant.now().toString()
        )
    }

    private fun findKotlinFiles(root: Path, options: CliOptions, config: AnalyzerConfig): List<Path> {
        val excludePatterns = listOf("**/build/**", "**/.gradle/**", "**/generated/**", "**/out/**") +
            config.exclude + options.exclude
        val includes = options.include
        return Files.walk(root).use { paths ->
            paths.filter { Files.isRegularFile(it) && (it.toString().endsWith(".kt") || it.toString().endsWith(".kts")) }
                .filter { file ->
                    val relative = root.relativize(file).toString().replace('\\', '/')
                    if (excludePatterns.any { globMatches(it, relative) }) return@filter false
                    if (includes.isNotEmpty() && includes.none { globMatches(it, relative) }) return@filter false
                    val isTest = relative.split('/').any { it.equals("test", true) || it.equals("tests", true) ||
                        it.equals("androidTest", true) || it.equals("commonTest", true) } ||
                        relative.substringAfterLast('/').endsWith("Test.kt")
                    !(options.skipTests ?: config.skipTests) || !isTest
                }.sorted().toList()
        }
    }

    private fun globMatches(pattern: String, path: String): Boolean = runCatching {
        val matcher = java.nio.file.FileSystems.getDefault().getPathMatcher("glob:$pattern")
        val candidate = Path.of(path)
        matcher.matches(candidate) || matcher.matches(candidate.fileName)
    }.getOrDefault(false)

    private fun detectContext(root: Path, override: String?, content: String = ""): ProjectContext {
        val gradleText = listOf("build.gradle.kts", "build.gradle", "settings.gradle.kts", "settings.gradle")
            .map { root.resolve(it) }.filter { Files.isRegularFile(it) }.joinToString("\n") { Files.readString(it) }
        val lower = gradleText.lowercase(Locale.ROOT)
        val sourceImportsAndroid = Regex("""(?m)^\s*import\s+(?:android\.|androidx\.compose\.)""").containsMatchIn(content)
        val android = "com.android" in lower || "androidx.compose" in lower || sourceImportsAndroid
        val supportedTypes = setOf("android", "compose", "ktor", "spring", "multiplatform", "library", "application")
        if (override != null && override !in supportedTypes) {
            throw CliException("Unsupported projectType '$override'. Use one of ${supportedTypes.sorted().joinToString()}.")
        }
        val type = override ?: when {
            "kotlin(\"multiplatform\")" in lower || "kotlin-multiplatform" in lower -> "multiplatform"
            "io.ktor" in lower || Regex("""(?m)^\s*import\s+io\.ktor\.""").containsMatchIn(content) -> "ktor"
            "org.springframework" in lower || "spring-boot" in lower ||
                Regex("""(?m)^\s*import\s+org\.springframework\.""").containsMatchIn(content) -> "spring"
            android -> if ("compose" in lower) "compose" else "android"
            "application" in lower -> "application"
            else -> "library"
        }
        val version = Regex("""(?:kotlin\([^)]*\)|org\.jetbrains\.kotlin(?:\.[A-Za-z0-9_-]+)?|kotlin-gradle-plugin)\s*(?:version\s*)?["'= ]{0,8}([0-9]+\.[0-9]+(?:\.[0-9]+)?)""")
            .find(gradleText)?.groupValues?.get(1)
        return ProjectContext(type, version, android || type in setOf("android", "compose"))
    }

    private fun structureFindings(file: String, content: String, config: AnalyzerConfig): List<Finding> {
        val lines = content.lines()
        val results = mutableListOf<Finding>()
        val longFunctionThreshold = config.ruleThreshold["KA-STRUCT-001"] ?: 60
        val longClassThreshold = config.ruleThreshold["KA-STRUCT-002"] ?: 300
        val analysisLines = stripComments(content).map { maskQuotedText(it) }
        val functions = Regex("""\bfun\s+([A-Za-z_][A-Za-z0-9_]*)\s*\(""")
        for ((index, line) in lines.withIndex()) {
            val match = functions.find(analysisLines[index])
            if (match != null) {
                val name = match.groupValues[1]
                val openLine = (index until lines.size).firstOrNull { analysisLines[it].contains('{') }
                if (openLine != null) {
                    var depth = 0
                    var end = openLine
                    for (lineIndex in openLine until lines.size) {
                        val clean = analysisLines[lineIndex]
                        depth += clean.count { it == '{' } - clean.count { it == '}' }
                        end = lineIndex
                        if (depth <= 0) break
                    }
                    val length = (index..end).count { analysisLines[it].isNotBlank() }
                    if (length > longFunctionThreshold) results += finding(file, index + 1, "KA-STRUCT-001", name)
                    val params = analysisLines[index].substringAfter('(', "").substringBefore(')', "")
                    if (params.count { it == ',' } >= 6) results += finding(file, index + 1, "KA-STRUCT-005", name)
                }
            }
        }
        val controlDepths = mutableListOf<Int>()
        var braceDepth = 0
        analysisLines.forEachIndexed { index, line ->
            val depthBeforeLine = braceDepth
            val controlOpens = Regex("""\b(if|for|while|when|try)\b[^{}]*\{""").findAll(line).count()
            repeat(controlOpens) { controlDepths += depthBeforeLine + it + 1 }
            braceDepth = (braceDepth + line.count { it == '{' } - line.count { it == '}' }).coerceAtLeast(0)
            controlDepths.removeAll { it > braceDepth }
            if (controlDepths.size > 4) {
                results += finding(file, index + 1, "KA-STRUCT-003", "nested control flow")
            }
        }
        val analysisContent = analysisLines.joinToString("\n")
        Regex("""\b(class|object|interface)\s+([A-Za-z_][A-Za-z0-9_]*)[^{]*\{""").findAll(analysisContent).forEach { match ->
            val line = analysisContent.substring(0, match.range.first).count { it == '\n' } + 1
            val start = match.range.last
            var depth = 1
            var end = start + 1
            while (end < analysisContent.length && depth > 0) {
                when (analysisContent[end]) {
                    '{' -> depth++
                    '}' -> depth--
                }
                end++
            }
            val bodyLines = analysisContent.substring(start, end.coerceAtMost(analysisContent.length)).lines().count { it.isNotBlank() }
            if (bodyLines > longClassThreshold) results += finding(file, line, "KA-STRUCT-002", match.groupValues[2])
        }
        val codeLines = analysisLines.mapIndexed { i, line -> i to line }
        codeLines.forEach { (i, line) ->
            val code = line.trim()
            if (code.matches(Regex(""".*\b(?:if|for|while|when)\b.*\b[2-9][0-9]*\b.*""")) &&
                !code.contains("const val") && !code.contains("enum class")) {
                Regex("""\b[2-9][0-9]*\b""").find(code)?.let {
                    results += finding(file, i + 1, "KA-STRUCT-004", it.value)
                }
            }
            if (Regex("""\bTODO\s*\(""").containsMatchIn(line)) {
                results += finding(file, i + 1, "KA-STRUCT-007", "TODO")
            }
            if (Regex("""\bcatch\s*\([^)]*\)\s*\{\s*}""").containsMatchIn(line)) {
                results += finding(file, i + 1, "KA-STRUCT-008", "catch")
            }
        }
        return results
    }

    private fun finding(file: String, line: Int, id: String, symbol: String): Finding {
        val rule = RuleCatalog.find(id) ?: error("Missing built-in rule $id")
        return Finding(file, line, rule, rule.message.replace("{symbol}", symbol), symbol)
    }

    private fun suppressionRule() = RuleCatalog.find("KA-SUPPRESS-001")!!

    private fun maskQuotedText(line: String): String =
        Regex("""("(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*')""").replace(line, " ")

    private fun stripComments(content: String): List<String> {
        var blockDepth = 0
        var quote: Char? = null
        var rawString = false
        var escaped = false
        return content.lines().map { line ->
            val output = StringBuilder()
            var index = 0
            while (index < line.length) {
                if (blockDepth > 0) {
                    if (line.startsWith("/*", index)) {
                        blockDepth++
                        output.append("  ")
                        index += 2
                    } else if (line.startsWith("*/", index)) {
                        blockDepth--
                        output.append("  ")
                        index += 2
                    } else {
                        output.append(' ')
                        index++
                    }
                    continue
                }
                if (rawString) {
                    if (line.startsWith("\"\"\"", index)) {
                        output.append("   ")
                        index += 3
                        rawString = false
                        quote = null
                    } else {
                        output.append(' ')
                        index++
                    }
                    continue
                }
                if (quote != null) {
                    val character = line[index++]
                    output.append(character)
                    if (escaped) escaped = false
                    else if (character == '\\') escaped = true
                    else if (character == quote) quote = null
                    continue
                }
                when {
                    line.startsWith("//", index) -> break
                    line.startsWith("/*", index) -> {
                        blockDepth++
                        output.append("  ")
                        index += 2
                    }
                    line.startsWith("\"\"\"", index) -> {
                        rawString = true
                        quote = '"'
                        output.append("   ")
                        index += 3
                    }
                    line[index] == '"' || line[index] == '\'' -> {
                        quote = line[index]
                        output.append(line[index++])
                    }
                    else -> output.append(line[index++])
                }
            }
            output.toString()
        }
    }

    private fun codeLineCount(content: String): Int {
        var inBlockComment = false
        return content.lines().count { line ->
            val clean = buildString {
                var index = 0
                while (index < line.length) {
                    if (inBlockComment) {
                        val close = line.indexOf("*/", index)
                        if (close < 0) break
                        inBlockComment = false
                        index = close + 2
                    } else if (line.startsWith("/*", index)) {
                        inBlockComment = true
                        index += 2
                    } else {
                        append(line[index++])
                    }
                }
            }.trim()
            clean.isNotEmpty() && !clean.startsWith("//")
        }
    }

    private fun defaultWeights(type: String): Map<String, Double> = when (type) {
        "library" -> mapOf("idiomatic" to 1.4, "nullSafety" to 1.2, "coroutines" to 1.0, "structure" to 0.8, "androidCompose" to 1.0)
        "android", "compose" -> mapOf("idiomatic" to 1.0, "nullSafety" to 1.0, "coroutines" to 1.0, "structure" to 0.8, "androidCompose" to 1.5)
        else -> Category.entries.associate { it.key to 1.0 }
    }

    private fun grade(score: Double): String = when {
        score >= 90 -> "A"
        score >= 80 -> "B"
        score >= 70 -> "C"
        score >= 60 -> "D"
        else -> "F"
    }

    private val categoryDecay = mapOf(
        Category.IDIOMATIC to 0.015,
        Category.NULL_SAFETY to 0.015,
        Category.COROUTINES to 0.015,
        Category.STRUCTURE to 0.012,
        Category.ANDROID_COMPOSE to 0.015
    )
}

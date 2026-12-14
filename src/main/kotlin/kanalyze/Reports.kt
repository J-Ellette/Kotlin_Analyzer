package kanalyze

import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale

object Reports {
    fun write(result: AnalysisResult, formats: Set<String>, outputDirectory: Path): List<Path> {
        Files.createDirectories(outputDirectory)
        val written = mutableListOf<Path>()
        if ("html" in formats) {
            val path = outputDirectory.resolve("kanalyze-report.html")
            Files.writeString(path, html(result))
            written.add(path)
        }
        if ("json" in formats) {
            val path = outputDirectory.resolve("kanalyze-report.json")
            Files.writeString(path, json(result))
            written.add(path)
        }
        if ("csv" in formats) {
            val path = outputDirectory.resolve("kanalyze-report.csv")
            Files.writeString(path, csv(result))
            written.add(path)
        }
        printTerminal(result, written)
        return written
    }

    fun printTerminal(result: AnalysisResult, outputs: List<Path> = emptyList()) {
        println("Kotlin Analyzer 0.1.0")
        println("Target: ${result.target}  |  Project: ${result.context.type}  |  Mode: ${result.mode}  |  Depth: ${result.depth}")
        println("Overall: ${result.overallGrade} (${result.overallScore.round1()})")
        println()
        println("Category grades")
        result.scores.forEach { score ->
            val confidence = if (score.partialConfidence) " (partial confidence)" else ""
            println("  ${score.category.label.padEnd(19)} ${score.grade} (${score.score.round1()})  ${score.findingCount} finding(s)$confidence")
        }
        if (result.findings.isEmpty()) println("\nNo findings. Nice work!")
        else {
            println("\nTop fixes")
            result.findings.sortedWith(compareByDescending<Finding> { it.rule.severity.points }
                .thenBy { effortRank(it.rule.effort) }.thenBy { it.file }.thenBy { it.line })
                .take(5).forEach {
                    println("  ${it.rule.id} ${it.file}:${it.line} — ${it.message} [${it.rule.severity.name.lowercase()}]")
                }
        }
        if (result.mode == "learn") {
            val focus = result.scores.filter { it.findingCount > 0 }.minByOrNull { it.score }
            if (focus != null) println("\nFocus next: ${focus.category.label} — ${focus.findingCount} finding(s) currently reduce this category.")
        } else {
            val hotspot = result.findings.groupBy { it.file }.mapValues { (_, rows) -> rows.sumOf { it.rule.severity.points } }
                .maxByOrNull { it.value }
            if (hotspot != null) println("\nHotspot: ${hotspot.key} (${hotspot.value} weighted point(s))")
        }
        if (result.mode == "audit" && result.suppressions.isNotEmpty()) {
            println("Suppressions: ${result.suppressions.size} (${result.suppressions.count { !it.valid }} without a reason)")
        }
        result.notes.forEach { println("\nNote: $it") }
        println("\nAnalyzed ${result.sourceFiles} Kotlin file(s), ${result.codeLines} non-blank/non-comment line(s).")
        outputs.forEach { println("Report written: ${it.toAbsolutePath()}") }
    }

    fun json(result: AnalysisResult): String = buildString {
        appendLine("{")
        appendLine("""  "schemaVersion": 1,""")
        appendLine("""  "metadata": {""")
        appendLine("""    "toolVersion": "0.1.0",""")
        appendLine("""    "ruleSetVersion": "1",""")
        appendLine("""    "target": ${q(result.target)},""")
        appendLine("""    "generatedAt": ${q(result.generatedAt)},""")
        appendLine("""    "mode": ${q(result.mode)},""")
        appendLine("""    "depth": ${q(result.depth)},""")
        appendLine("""    "projectType": ${q(result.context.type)},""")
        appendLine("""    "kotlinVersion": ${result.context.kotlinVersion?.let(::q) ?: "null"},""")
        appendLine("""    "sourceFiles": ${result.sourceFiles},""")
        appendLine("""    "codeLines": ${result.codeLines}""")
        appendLine("  },")
        appendLine("""  "overall": {"score": ${result.overallScore.round1()}, "grade": ${q(result.overallGrade)}},""")
        appendLine("""  "categories": [""")
        result.scores.forEachIndexed { index, score ->
            val comma = if (index == result.scores.lastIndex) "" else ","
            val deductions = score.deductions.entries.joinToString(", ") { "${q(it.key)}: ${it.value}" }
            appendLine("""    {"name": ${q(score.category.label)}, "score": ${score.score.round1()}, "grade": ${q(score.grade)}, "findings": ${score.findingCount}, "confidence": ${q(if (score.partialConfidence) "partial" else "full")}, "deductions": {$deductions}}$comma""")
        }
        appendLine("  ],")
        appendLine("""  "skippedRules": [${result.skippedRules.joinToString(", ") { q(it) }}],""")
        appendLine("""  "notes": [${result.notes.joinToString(", ") { q(it) }}],""")
        appendLine("""  "suppressions": [${result.suppressions.joinToString(", ") { suppression ->
            """{"file": ${q(suppression.file)}, "line": ${suppression.line}, "ruleId": ${q(suppression.ruleId)}, "reason": ${q(suppression.reason)}, "valid": ${suppression.valid}}"""
        }}],""")
        appendLine("""  "findings": [""")
        result.findings.forEachIndexed { index, finding ->
            val comma = if (index == result.findings.lastIndex) "" else ","
            val rule = finding.rule
            appendLine("    {")
            appendLine("""      "file": ${q(finding.file)},""")
            appendLine("""      "line": ${finding.line},""")
            appendLine("""      "ruleId": ${q(rule.id)},""")
            appendLine("""      "category": ${q(rule.category.label)},""")
            appendLine("""      "severity": ${q(rule.severity.name.lowercase())},""")
            appendLine("""      "message": ${q(finding.message)},""")
            appendLine("""      "symbol": ${q(finding.symbol)},""")
            appendLine("""      "guidance": {"title": ${q(rule.title)}, "why": ${q(rule.why)}, "before": ${q(rule.before)}, "after": ${q(rule.after)}, "steps": [${rule.steps.joinToString(", ") { q(it) }}], "effort": ${q(rule.effort.name.lowercase())}, "autoFixable": ${rule.autoFixable}, "references": [${rule.references.joinToString(", ") { q(it) }}]}""")
            appendLine("    }$comma")
        }
        appendLine("  ]")
        appendLine("}")
    }

    fun html(result: AnalysisResult): String = buildString {
        appendLine("<!doctype html>")
        appendLine("<html lang=\"en\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">")
        appendLine("<title>Kotlin Analyzer report</title>")
        appendLine("<style>body{font:16px system-ui,sans-serif;max-width:1100px;margin:2rem auto;padding:0 1rem;color:#17202a}table{border-collapse:collapse;width:100%}th,td{text-align:left;padding:.6rem;border-bottom:1px solid #ddd}code,pre{background:#f4f6f7;padding:.2rem .4rem}details{margin:1rem 0;padding:1rem;border:1px solid #ddd;border-radius:.4rem}.grade{font-size:2rem;font-weight:bold}.muted{color:#566573}</style></head><body>")
        appendLine("<h1>Kotlin Analyzer</h1><p class=\"muted\">${esc(result.target)} · ${esc(result.context.type)} · ${esc(result.mode)} mode · ${esc(result.depth)} analysis</p>")
        appendLine("<p class=\"grade\">Overall ${esc(result.overallGrade)} — ${result.overallScore.round1()}/100</p>")
        appendLine("<h2>Category grades</h2><table><thead><tr><th>Category</th><th>Grade</th><th>Score</th><th>Findings</th><th>Confidence</th></tr></thead><tbody>")
        result.scores.forEach { score ->
            appendLine("<tr><td>${esc(score.category.label)}</td><td>${score.grade}</td><td>${score.score.round1()}</td><td>${score.findingCount}</td><td>${if (score.partialConfidence) "Partial" else "Full"}</td></tr>")
        }
        appendLine("</tbody></table>")
        if (result.mode == "audit") {
            appendLine("<h2>Hotspots</h2><ol>")
            result.findings.groupBy { it.file }.mapValues { (_, rows) -> rows.sumOf { it.rule.severity.points } }
                .entries.sortedByDescending { it.value }.take(10).forEach {
                    appendLine("<li><code>${esc(it.key)}</code> — ${it.value} weighted points</li>")
                }
            appendLine("</ol>")
            if (result.suppressions.isNotEmpty()) {
                appendLine("<h2>Suppressions</h2><table><thead><tr><th>File:line</th><th>Rule</th><th>Reason</th><th>Status</th></tr></thead><tbody>")
                result.suppressions.forEach { suppression ->
                    appendLine("<tr><td><code>${esc(suppression.file)}:${suppression.line}</code></td><td>${esc(suppression.ruleId)}</td><td>${esc(suppression.reason)}</td><td>${if (suppression.valid) "Valid" else "Missing reason"}</td></tr>")
                }
                appendLine("</tbody></table>")
            }
            appendLine("<h2>Findings by module and file</h2>")
            result.findings.groupBy { moduleOf(it.file) }.toSortedMap().forEach { (module, moduleFindings) ->
                appendLine("<h3>${esc(module)}</h3>")
                findingTable(moduleFindings)
            }
        } else {
            appendLine("<h2>Findings by concept</h2>")
            result.findings.groupBy { it.rule.id }.toSortedMap().forEach { (id, entries) ->
                val first = entries.first()
                appendLine("<details><summary>${esc(id)} — ${esc(first.message)} (${entries.size})</summary>")
                appendLine("<p>${esc(first.rule.why)}</p><pre>Before: ${esc(first.rule.before)}\nAfter:  ${esc(first.rule.after)}</pre>")
                appendLine("<ol>${first.rule.steps.joinToString("") { "<li>${esc(it)}</li>" }}</ol>")
                appendLine("<ul>${first.rule.references.joinToString("") { "<li><a href=\"${esc(it)}\">${esc(it)}</a></li>" }}</ul>")
                entries.forEach { appendLine("<p><code>${esc(it.file)}:${it.line}</code> — ${esc(it.message)}</p>") }
                appendLine("</details>")
            }
        }
        appendLine("<h2>Improvement plan</h2>")
        listOf(Effort.TRIVIAL to "Quick wins", Effort.SMALL to "Medium refactors", Effort.REFACTOR to "Structural changes")
            .forEach { (effort, title) ->
                val entries = result.findings.filter { it.rule.effort == effort || (effort == Effort.TRIVIAL && it.rule.autoFixable) }
                    .distinctBy { it.rule.id }.sortedByDescending { it.rule.severity.points }
                if (entries.isNotEmpty()) {
                    appendLine("<h3>$title</h3><ul>${entries.joinToString("") { "<li>${esc(it.rule.id)} — ${esc(it.rule.title)}</li>" }}</ul>")
                }
            }
        if (result.notes.isNotEmpty()) appendLine("<h2>Analysis notes</h2><ul>${result.notes.joinToString("") { "<li>${esc(it)}</li>" }}</ul>")
        appendLine("<footer class=\"muted\">Generated ${esc(result.generatedAt)} · Kotlin Analyzer 0.1.0</footer></body></html>")
    }

    private fun StringBuilder.findingTable(findings: List<Finding>) {
        appendLine("<table><thead><tr><th>File:line</th><th>Rule</th><th>Severity</th><th>Finding</th></tr></thead><tbody>")
        findings.sortedWith(compareBy({ it.file }, { it.line }, { it.rule.id })).forEach { finding ->
            appendLine("<tr><td><code>${esc(finding.file)}:${finding.line}</code></td><td>${esc(finding.rule.id)}</td><td>${finding.rule.severity.name.lowercase()}</td><td>${esc(finding.message)}")
            appendLine("<details><summary>Guidance</summary><p>${esc(finding.rule.why)}</p><pre>Before: ${esc(finding.rule.before)}\nAfter: ${esc(finding.rule.after)}</pre><ol>${finding.rule.steps.joinToString("") { "<li>${esc(it)}</li>" }}</ol></details>")
            appendLine("</td></tr>")
        }
        appendLine("</tbody></table>")
    }

    fun csv(result: AnalysisResult): String = buildString {
        appendLine("file,line,rule_id,category,severity,message,symbol,effort")
        result.findings.forEach { finding ->
            appendLine(listOf(finding.file, finding.line.toString(), finding.rule.id, finding.rule.category.label,
                finding.rule.severity.name.lowercase(), finding.message, finding.symbol, finding.rule.effort.name.lowercase())
                .joinToString(",") { csvCell(it) })
        }
    }

    private fun csvCell(value: String): String = "\"${value.replace("\"", "\"\"")}\""
    private fun q(value: String): String = buildString {
        append('"')
        value.forEach { character ->
            when (character) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                in '\u0000'..'\u001F' -> append("\\u%04x".format(character.code))
                else -> append(character)
            }
        }
        append('"')
    }
    private fun esc(value: String): String = value.replace("&", "&amp;").replace("<", "&lt;")
        .replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;")
    private fun moduleOf(file: String): String = file.substringBefore("/src/", file.substringBefore('/'))
        .ifBlank { "root module" }
    private fun effortRank(effort: Effort): Int = when (effort) {
        Effort.TRIVIAL -> 0
        Effort.SMALL -> 1
        Effort.REFACTOR -> 2
    }
    private fun Double.round1(): String = String.format(Locale.ROOT, "%.1f", this)
}

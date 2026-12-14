package kanalyze

import java.nio.file.Files
import java.nio.file.Path

object ConfigLoader {
    fun load(path: Path?): AnalyzerConfig {
        if (path == null || !Files.isRegularFile(path)) return AnalyzerConfig()
        val lines = Files.readAllLines(path)
        var section = ""
        var currentRule: String? = null
        val excludes = mutableListOf<String>()
        val weights = linkedMapOf<String, Double>()
        val enabled = linkedMapOf<String, Boolean>()
        val severities = linkedMapOf<String, Severity>()
        val thresholds = linkedMapOf<String, Int>()
        var projectType: String? = null
        var depth: String? = null
        var mode: String? = null
        var skipTests = false

        lines.forEachIndexed { index, raw ->
            val line = raw.substringBefore('#').trimEnd()
            if (line.isBlank()) return@forEachIndexed
            val trimmed = line.trim()
            if (!raw.startsWith(" ") && trimmed.endsWith(":")) {
                section = trimmed.removeSuffix(":").trim()
                currentRule = null
                return@forEachIndexed
            }
            if (trimmed.startsWith("- ") && section == "exclude") {
                excludes += scalar(trimmed.removePrefix("- "))
                return@forEachIndexed
            }
            val keyValue = trimmed.split(":", limit = 2)
            if (keyValue.size != 2) throw CliException("Invalid config at ${path}:${index + 1}")
            val key = scalar(keyValue[0])
            val value = scalar(keyValue[1])
            when (section) {
                "weights" -> if (value.isNotEmpty()) weights[key] = value.toDoubleOrNull()
                    ?: throw CliException("Invalid weight for '$key' at ${path}:${index + 1}")
                "rules" -> {
                    if (raw.startsWith("  ") && key.startsWith("KA-") && value.isEmpty()) {
                        currentRule = key
                    } else if (currentRule != null) {
                        when (key) {
                            "enabled" -> enabled[currentRule!!] = value.toBooleanStrictOrNull()
                                ?: throw CliException("Invalid enabled value at ${path}:${index + 1}")
                            "severity" -> severities[currentRule!!] = Severity.parse(value)
                            "threshold" -> thresholds[currentRule!!] = value.toIntOrNull()
                                ?: throw CliException("Invalid threshold at ${path}:${index + 1}")
                        }
                    }
                }
                else -> when (key) {
                    "projectType" -> projectType = value
                    "depth" -> depth = value
                    "mode" -> mode = value
                    "skipTests" -> skipTests = value.toBooleanStrictOrNull()
                        ?: throw CliException("Invalid skipTests value at ${path}:${index + 1}")
                }
            }
        }
        return AnalyzerConfig(projectType, depth, mode, excludes, skipTests, weights, enabled, severities, thresholds)
    }

    private fun scalar(value: String): String = value.trim().removeSurrounding("\"").removeSurrounding("'")
}

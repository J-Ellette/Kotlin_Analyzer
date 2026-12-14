package kanalyze

import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit

fun main(args: Array<String>) {
    try {
        run(args)
    } catch (error: CliException) {
        System.err.println("Error: ${error.message}")
        System.exit(2)
    } catch (error: IllegalArgumentException) {
        System.err.println("Error: ${error.message}")
        System.exit(2)
    } catch (_: HelpRequested) {
        return
    }
}

private fun run(args: Array<String>) {
    if (args.isEmpty() || args.first() in setOf("--help", "-h", "help")) {
        printUsage()
        return
    }
    when (args.first()) {
        "rules" -> {
            if (args.size > 1) throw CliException("'rules' does not take arguments.")
            RuleCatalog.rules.forEach { rule ->
                println("${rule.id.padEnd(16)} ${rule.category.label.padEnd(19)} ${rule.severity.name.lowercase().padEnd(8)} ${rule.title}")
            }
            println("\n${RuleCatalog.rules.size} rules")
            return
        }
        "explain" -> {
            val id = args.getOrNull(1) ?: throw CliException("Usage: kanalyze explain <rule-id>")
            if (args.size > 2) throw CliException("'explain' takes one rule ID.")
            val rule = RuleCatalog.find(id) ?: throw CliException("Unknown rule '$id'. Run 'kanalyze rules' to list available rules.")
            println("${rule.id}: ${rule.title}")
            println("Category: ${rule.category.label} | Severity: ${rule.severity.name.lowercase()} | Source: ${rule.source} | Requires: ${rule.requires.name.lowercase()}")
            println("\nWhy it matters\n${rule.why}")
            println("\nBefore\n${rule.before}\n\nAfter\n${rule.after}")
            println("\nHow to fix")
            rule.steps.forEachIndexed { index, step -> println("${index + 1}. $step") }
            println("\nEffort: ${rule.effort.name.lowercase()} | Auto-fixable: ${if (rule.autoFixable) "yes" else "no"}")
            rule.references.forEach { println("Reference: $it") }
            return
        }
    }

    val options = parseOptions(args)
    val remote = isGitHubTarget(options.target)
    if (!remote && options.ref != null) throw CliException("--ref can only be used with a GitHub repository.")
    if (remote && options.requestedDepth == "deep" && !options.trustBuild) {
        throw CliException("Deep mode for a remote repository requires --trust-build. Remote repositories default to fast mode.")
    }
    var temporary: Path? = null
    try {
        val root = if (remote) {
            temporary = Files.createTempDirectory("kanalyze-")
            checkout(options.target, options.ref, temporary!!)
            temporary!!
        } else {
            val local = Path.of(options.target).toAbsolutePath().normalize()
            if (!Files.isDirectory(local)) throw CliException("Target is not a directory: $local")
            local
        }
        val explicitConfig = options.configPath?.let { Path.of(it).toAbsolutePath().normalize() }
        val configFile = explicitConfig ?: root.resolve("kanalyze.yml")
        if (explicitConfig != null && !Files.isRegularFile(explicitConfig)) {
            throw CliException("Config file does not exist: $explicitConfig")
        }
        val config = ConfigLoader.load(configFile)
        if ("csv" in options.formats && (options.mode ?: config.mode ?: "learn") != "audit") {
            throw CliException("CSV output is available in audit mode only (use --mode audit).")
        }
        if (remote && (options.requestedDepth ?: config.depth) == "deep" && !options.trustBuild) {
            throw CliException("Deep mode for a remote repository requires --trust-build. Remote repositories default to fast mode.")
        }
        val result = Analyzer().analyze(root, options.target, options, config, remote)
        val outputDirectory = options.outputDirectory ?: Path.of(".").toAbsolutePath().normalize()
        Reports.write(result, options.formats, outputDirectory)
    } finally {
        temporary?.let(::deleteTree)
    }
}

private fun parseOptions(args: Array<String>): CliOptions {
    var target: String? = null
    var ref: String? = null
    var mode: String? = null
    var depth: String? = null
    var trustBuild = false
    var skipTests: Boolean? = null
    var configPath: String? = null
    var outputDirectory: Path? = null
    val includes = mutableListOf<String>()
    val excludes = mutableListOf<String>()
    val formats = linkedSetOf<String>()
    var index = 0
    while (index < args.size) {
        val arg = args[index]
        if (!arg.startsWith("--")) {
            if (target != null) throw CliException("Unexpected argument '$arg'.")
            target = arg
            index++
            continue
        }
        fun value(): String {
            if (index + 1 >= args.size || args[index + 1].startsWith("--")) {
                throw CliException("Option $arg requires a value.")
            }
            index++
            return args[index]
        }
        when (arg) {
            "--ref" -> ref = value()
            "--mode" -> mode = value().lowercase()
            "--deep" -> depth = "deep"
            "--fast" -> depth = "fast"
            "--trust-build" -> trustBuild = true
            "--include" -> includes += value()
            "--exclude" -> excludes += value()
            "--skip-tests" -> skipTests = true
            "--config" -> configPath = value()
            "--format" -> formats += value().split(',').map { it.trim().lowercase() }
            "--output-dir" -> outputDirectory = Path.of(value()).toAbsolutePath().normalize()
            "--help", "-h" -> {
                printUsage()
                throw HelpRequested()
            }
            else -> throw CliException("Unknown option '$arg'.")
        }
        index++
    }
    val input = target ?: throw CliException("A local directory or public GitHub repository is required.")
    val selectedFormats = if (formats.isEmpty()) setOf("terminal") else formats
    val unknown = selectedFormats - setOf("terminal", "html", "json", "csv")
    if (unknown.isNotEmpty()) throw CliException("Unknown format(s): ${unknown.joinToString()}")
    if ("csv" in selectedFormats && mode != null && mode != "audit") {
        throw CliException("CSV output is available in audit mode only (use --mode audit).")
    }
    return CliOptions(input, ref, mode, depth, trustBuild, includes, excludes, skipTests,
        configPath, selectedFormats, outputDirectory)
}

private class HelpRequested : RuntimeException()

private fun isGitHubTarget(target: String): Boolean =
    target.startsWith("github.com/") || target.startsWith("https://github.com/") || target.startsWith("http://github.com/")

private fun checkout(target: String, ref: String?, destination: Path) {
    val uri = runCatching { URI(if (target.startsWith("github.com/")) "https://$target" else target) }
        .getOrElse { throw CliException("Invalid GitHub URL: $target") }
    if (uri.scheme != "https" || uri.host != "github.com" ||
        uri.userInfo != null || uri.query != null || uri.fragment != null) {
        throw CliException("Only public github.com repository URLs are supported.")
    }
    val segments = uri.path.trim('/').split('/')
    if (segments.size != 2 || segments.any { it.isBlank() || it == "." || it == ".." }) {
        throw CliException("GitHub target must be github.com/<owner>/<repository>.")
    }
    if (ref != null && (!ref.matches(Regex("[A-Za-z0-9._/-]+")) || ref.startsWith("-") || ".." in ref)) {
        throw CliException("Invalid Git ref '$ref'.")
    }
    val repoName = segments[1].removeSuffix(".git")
    if (!segments[0].matches(Regex("[A-Za-z0-9_.-]+")) || !repoName.matches(Regex("[A-Za-z0-9_.-]+"))) {
        throw CliException("Invalid GitHub repository path.")
    }
    val cloneUrl = "https://github.com/${segments[0]}/$repoName.git"
    runGit(destination, listOf("init", "--quiet"))
    runGit(destination, listOf("remote", "add", "origin", cloneUrl))
    val fetchArgs = mutableListOf("fetch", "--depth", "1", "--quiet", "origin")
    if (ref != null) fetchArgs += ref
    runGit(destination, fetchArgs)
    runGit(destination, listOf("checkout", "--quiet", "--detach", "FETCH_HEAD"))
}

private fun runGit(directory: Path, args: List<String>) {
    val output = Files.createTempFile("kanalyze-git-", ".log")
    try {
        val process = ProcessBuilder(listOf("git") + args)
            .directory(directory.toFile())
            .redirectErrorStream(true)
            .redirectOutput(output.toFile())
            .apply { environment()["GIT_TERMINAL_PROMPT"] = "0" }
            .start()
        if (!process.waitFor(90, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            throw CliException("Git operation timed out.")
        }
        if (process.exitValue() != 0) {
            val detail = Files.readString(output).trim().take(500)
            throw CliException("Git operation failed: ${detail.ifBlank { args.first() }}")
        }
    } catch (error: java.io.IOException) {
        throw CliException("Unable to run git; install Git and ensure it is on PATH.")
    } finally {
        Files.deleteIfExists(output)
    }
}

private fun deleteTree(path: Path) {
    if (!Files.exists(path)) return
    Files.walk(path).use { paths ->
        paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
    }
}

private fun printUsage() {
    println(
        """
        Kotlin Analyzer 0.1.0
        Usage:
          kanalyze <path-or-github-url> [options]
          kanalyze explain <rule-id>
          kanalyze rules

        Options:
          --ref <branch|tag|commit>  GitHub revision
          --mode <learn|audit>       Report organization (default: learn)
          --deep | --fast            Request analysis depth (deep falls back to fast)
          --trust-build              Permit requesting deep mode for a remote repo
          --include <glob>           Include matching Kotlin sources (repeatable)
          --exclude <glob>           Exclude matching paths (repeatable)
          --skip-tests               Exclude test source sets
          --config <file>            Config file (default: kanalyze.yml in target)
          --format <list>            terminal, html, json, csv (comma-separated)
          --output-dir <directory>   Where report files are written
        """.trimIndent()
    )
}

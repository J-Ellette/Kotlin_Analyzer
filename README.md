# Kotlin Analyzer

Kotlin Analyzer is a JVM command-line tool that scans one Kotlin repository, reports actionable findings, and assigns deterministic category and overall grades.

## Build and run

Requirements: JDK 17–24 to build (the Gradle wrapper is 8.14.3), JDK 17 or newer to run, and Git for GitHub targets.

```shell
./gradlew test
./gradlew fatJar
./gradlew installDist
java -jar build/libs/kotlin-analyzer-0.1.0-all.jar ./my-app
```

The installed `kanalyze` executable is in `build/install/kotlin-analyzer/bin/kanalyze`. The CLI can also be run during development with `./gradlew run --args='./my-app'`.

## Usage

```shell
kanalyze ./my-app
kanalyze github.com/org/repo --ref main
kanalyze ./my-app --mode audit --format html,json
kanalyze ./my-app --mode audit --format csv
kanalyze explain KA-NULL-001
kanalyze rules
```

Reports are written to the current directory by default; choose another destination with `--output-dir`. HTML, JSON and CSV reports are named `kanalyze-report.*`. A terminal summary is produced on every run.

Supported analysis options include `--ref`, `--mode`, `--deep`/`--fast`, `--trust-build`, repeatable `--include` and `--exclude` globs, `--skip-tests`, `--config`, `--format` and `--output-dir`. Public GitHub repositories are fetched shallowly and removed after the run. Private repositories are not supported.

## Configuration

`kanalyze.yml` is optional and is read from the analyzed repository root unless `--config` is supplied:

```yaml
projectType: android
depth: fast
mode: learn
exclude:
  - "**/generated/**"
skipTests: false
weights:
  coroutines: 1.5
  structure: 0.8
rules:
  KA-STRUCT-001:
    enabled: true
    threshold: 60
  KA-NULL-001:
    severity: critical
```

The analyzer supports project type and Kotlin version detection, test/source filtering, per-category weights, rule enablement/severity overrides, and function/class length thresholds. A `@Suppress("KA-NULL-001")` suppression must include a reason comment on the same line; otherwise the suppression itself is reported.

## Current analysis scope

The initial release includes 51 curated rules across Idiomatic Kotlin, Null safety, Coroutines, Structure and Android/Compose. It uses deterministic syntax heuristics and produces terminal, HTML and versioned JSON reports, plus CSV in audit mode. Android/Compose rules are shown only for Android or Compose projects.

Type-resolved Gradle analysis, detekt/ktlint integration, deep-mode classpath resolution, per-module grades, the audit heatmap, churn-weighted hotspots, and Homebrew packaging are not implemented yet. A requested deep run therefore falls back to fast syntax analysis and lists unavailable type-dependent rules; the tool does not execute a target repository's Gradle build scripts.

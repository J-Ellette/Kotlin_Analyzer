# Kotlin Analyzer — Product Spec

Dec 13, 2026 · @James Ellette

## Overview

Kotlin Analyzer is a command-line tool that reads a Kotlin codebase, grades it against best practices, and tells the developer exactly how to improve it. Point it at a local folder or a GitHub repo; it returns a letter grade per category, an overall grade, and a fix instruction for every finding.

**Audiences**

- **Individual developers leveling up:** want to learn idiomatic Kotlin from their own code, with clear explanations and examples.
- **Team leads auditing codebases:** want a repeatable, explainable grade, per-module breakdowns, and a list of where the debt concentrates.

**Goals**

- Deterministic grades: the same code always gets the same grade, so results compare across runs and developers.
- Every finding is actionable: why it matters, a before/after example, and how to fix it.
- Every grade is explainable down to the rules that cost points.

**Non-goals (for now)**

- No LLM-based review.
- No multi-repo or org-level analysis; one repo per run.
- No public rule catalog website.
- No automatic rewriting of code beyond what ktlint and detekt already auto-fix.

## Inputs and usage

The tool takes one repo per run, from a local path or a public GitHub URL.

```
kanalyze ./my-app
kanalyze github.com/org/repo --ref main
kanalyze ./my-app --mode audit --format html
kanalyze explain KA-NULL-001
kanalyze rules
```

| Option | What it does |
| --- | --- |
| `<path or URL>` | Local folder, or a public GitHub repo (shallow clone) |
| `--ref` | Branch, tag or commit for GitHub repos |
| `--mode learn \| audit` | Choose the report style (default: learn) |
| `--deep` / `--fast` | Force analysis depth (default: deep for local, fast for remote) |
| `--trust-build` | Allow deep mode to run a remote repo's Gradle build |
| `--include` / `--exclude` | Glob filters; `build/` and generated sources excluded by default |
| `--skip-tests` | Leave test source sets out of grading |
| `--format` | `terminal`, `html`, `json` (several allowed) |
| `--config` | Path to `kanalyze.yml` (default: repo root) |

**Commands**

- `kanalyze <target>` runs an analysis.
- `kanalyze explain <rule-id>` prints a rule's full guidance: why it matters, before/after, fix steps.
- `kanalyze rules` lists every rule with its category and severity.

**Context detection.** The tool reads the Gradle files and dependencies to identify the Kotlin version and project type (Android app, Compose UI, Ktor or Spring backend, Kotlin Multiplatform, library). The project type picks the default category weights and turns rule packs on or off.

## Modes: learn and audit

Both modes run the same engine and produce the same findings; they differ only in how the report is organized.

|  | Learn mode | Audit mode |
| --- | --- | --- |
| Audience | Individual developer | Team lead |
| Findings grouped by | Concept ("You use `!!` 14 times") | Module, then file |
| Guidance shown | Full: why, before/after, fix steps, doc links | Summary line + rule ID; full text on expand |
| Headline | "Focus next": the one category whose improvement raises the grade most | Overall grade + per-module grades |
| Extras | Progress tips, ordered quick wins first | Hotspot list, rule-violation heatmap, CSV/JSON export |

**Hotspots (audit mode).** Files ranked by weighted findings. When git history is present, ranking can be weighted by churn (commits touching the file in the last 90 days), since frequently changed files with many findings cost the team the most.

## Engine architecture

The engine is a six-stage pipeline. detekt and ktlint do the raw analysis; the normalization layer and scoring are ours, and they turn tool output into one consistent taxonomy, grade and set of instructions.

&#91;embedded content: analysis pipeline · 6 stages\]

The normalization layer is what makes this our own engine and not a detekt wrapper: it owns the rule IDs, categories, severities, weights and guidance text, whatever tool produced the finding. Custom rules are written against detekt-api and Kotlin PSI, so they run in the same pass as detekt's built-in rules.

## Analysis depth

Deep mode is the primary path; fast mode is the automatic fallback.

|  | Deep mode | Fast mode |
| --- | --- | --- |
| Analysis | Type-resolved | Syntax only |
| Needs a build | Yes (Gradle) | No |
| Speed | Slower first run; cached after | Seconds |
| Rules available | All | Rules that don't need types |
| Default for | Local folders | Remote repos, or when the build fails |

**Classpath resolution.** Deep mode uses the Gradle Tooling API (or an injected init script) to get the compile classpath per module and source set, then passes it to detekt's type-resolution mode and to custom type-aware rules.

**Security.** Deep mode executes the repo's Gradle build scripts, which can run arbitrary code.

- Local folders: runs by default; it's the user's own code.
- Remote repos: requires `--deep --trust-build`, or runs inside a container. Fast mode is the default.

**Fallback.** If the build or classpath resolution fails, the run continues in fast mode. The report lists skipped rules and marks each affected category grade **partial confidence**.

**Performance.** Reuse the Gradle daemon. Cache resolved classpaths keyed on a hash of build files and lockfiles, so repeat runs skip resolution.

**Requirements.** A JDK, plus the Android SDK (`ANDROID_HOME`) for Android projects. Both are checked before the run starts, with a clear message if missing.

## Grading categories

The MVP grades five categories; three more are planned as later rule packs.

| Category | Example checks | Source | Needs deep mode |
| --- | --- | --- | --- |
| Idiomatic Kotlin | `var` where `val` works; Java-isms (manual getters, `!= null` chains); missed data/sealed classes; nested scope functions | detekt + custom | Partly |
| Null safety | `!!` usage; platform-type leaks from Java APIs; `lateinit` misuse; unchecked casts | detekt + custom | Yes, for platform types |
| Coroutines | `GlobalScope`; blocking calls in `suspend` functions; swallowed `CancellationException`; hardcoded dispatchers; broken structured concurrency | custom | Yes |
| Structure | Function and class length; cyclomatic complexity; nesting depth; unnecessary `public` visibility; magic numbers | detekt | No |
| Android/Compose | `Context` or `View` held in a ViewModel or companion; work on the main thread; lifecycle-unaware flow collection; side effects in composition; missing `remember`; unstable parameters; modifier conventions; state hoisting | custom + existing Compose rule sets, mapped | Yes |
| *Later:* Testing | Test-to-source ratio; `Thread.sleep` in tests; coroutine test APIs | custom | — |
| *Later:* Build & dependencies | Version catalogs; outdated Kotlin/AGP; duplicate dependencies | custom | — |
| *Later:* Documentation & naming | KDoc on public API; naming conventions; generic names (`Manager`, `Helper`) | detekt + custom | — |

ktlint formatting findings are reported under Idiomatic Kotlin at low weight, since most are auto-fixable. The Android/Compose category only appears when the project uses Android or Compose.

## Rule catalog entry

Without an LLM, all improvement guidance comes from hand-written rule entries, so the catalog is the core of the product. Each rule ships with these fields:

| Field | Content |
| --- | --- |
| ID | Stable identifier, e.g. `KA-NULL-001` |
| Category | One of the grading categories |
| Severity | info, minor, major or critical |
| Source | detekt rule ID, ktlint rule ID, or custom |
| Requires | `deep` or `fast` |
| Why it matters | 2–3 sentences on the risk or cost |
| Before / after | A minimal code example of the problem and the fix |
| How to fix | Numbered steps |
| Effort | trivial, small or refactor |
| Auto-fixable | Yes if ktlint/detekt can fix it, otherwise no |
| References | Links to Kotlin docs or style guides |

Guidance text is templated so findings name the actual symbol and count, e.g. "`UserRepository.load()` uses `!!` 3 times."

Entries are stored as YAML or Markdown files in the tool's repo, versioned with the code. `kanalyze explain` and the HTML report both render from them.

## Scoring model

Scores are deterministic: finding density per category maps to a 0–100 score, then to a letter grade.

**1. Severity weights**

| Severity | Weight |
| --- | --- |
| info | 0 |
| minor | 1 |
| major | 3 |
| critical | 8 |

**2. Density per category** = sum of severity weights of its findings, divided by thousands of lines of Kotlin (KLOC, excluding blanks and comments). Normalizing by size keeps large repos from being penalized for size alone.

**3. Category score** uses a decay curve, where d is density and k is a per-category constant calibrated against reference repos:

```latex
\text{score} = 100 \cdot e^{-k \cdot d}
```

**4. Letter grade**

| Grade | Score |
| --- | --- |
| A | 90–100 |
| B | 80–89 |
| C | 70–79 |
| D | 60–69 |
| F | below 60 |

**5. Overall grade** = weighted average of category scores. Default weights depend on project type (a library weights public API and idioms higher; an Android app weights Android/Compose higher). Weights can be overridden in config.

**Explainability.** Every grade can be broken down to its rules: "Null safety: 71 (C). `!!` usage cost 14 points, platform-type leaks cost 9."

**Confidence.** A category graded without its deep-mode rules is labeled partial confidence in every report.

## Output and reports

Every run produces a terminal summary; HTML and JSON are opt-in via `--format`.

| Format | Contents | Main user |
| --- | --- | --- |
| Terminal | Overall grade, category grades, top 5 fixes, path to full report | Both |
| HTML | Full report in learn or audit layout; each finding with why, before/after, fix steps, effort | Both |
| JSON | Every finding, score and grade, plus run metadata (tool version, rule set version, depth, Kotlin version) | Team leads, scripts |
| CSV (audit mode) | One row per finding, for spreadsheets | Team leads |

**Every finding includes:** file and line, rule ID, category, severity, a one-line message naming the symbol, and the full guidance entry.

**Improvement plan.** Both modes end with fixes grouped as quick wins (trivial or auto-fixable), medium refactors, and structural changes, ordered by points recovered per unit of effort.

JSON output is stable and versioned, so separate runs can be compared by external scripts until trend tracking ships.

## Configuration

A `kanalyze.yml` at the repo root controls rules, weights and scope; every setting has a default, so the file is optional.

```yaml
projectType: android        # auto-detected if omitted
depth: deep                 # deep | fast
mode: learn                 # learn | audit
exclude:
  - "**/generated/**"
skipTests: false
weights:
  coroutines: 1.5
  structure: 0.8
rules:
  KA-STRUCT-004:            # long function
    enabled: true
    threshold: 60
  KA-NULL-001:
    severity: critical
```

**Inline suppression** uses Kotlin's `@Suppress("KA-NULL-001")` with a required reason comment on the same line. Suppressions without a reason are reported as findings themselves, and audit mode lists all suppressions.

## Limitations without an LLM

Rule-based analysis can't judge intent, so three areas get partial coverage through heuristics.

| Area | What we can't do | What we do instead |
| --- | --- | --- |
| Naming quality | Judge whether a name is misleading | Flag generic names (`Manager`, `Helper`, `data2`), very short names, boolean naming conventions |
| Design review | Spot a wrong abstraction or misplaced responsibility | Metrics: class size, coupling, function count, package dependency direction |
| Tailored advice | Write advice specific to the surrounding code | Templated guidance filled with the real symbol names and counts |

In return, grades are fully reproducible, runs cost nothing beyond compute, and no code leaves the machine.

## MVP scope and deferred work

The MVP is a deep-mode CLI with about 50 curated rules across five categories, for one local or public GitHub repo per run.

**In the MVP**

- CLI in Kotlin/JVM, distributed as a fat JAR and a Homebrew formula
- Local folders and public GitHub repos, one repo per run
- Deep mode with automatic fallback to fast mode; opt-in for remote repos
- Categories: Idiomatic Kotlin, Null safety, Coroutines, Structure, Android/Compose
- About 50 rules, each with a full guidance entry
- Learn and audit modes
- Terminal, HTML and JSON output (CSV in audit mode)
- `explain` and `rules` commands
- `kanalyze.yml` config and inline suppressions

**Deferred**

| Item | Why deferred |
| --- | --- |
| Private repos | Needs token handling and auth UX |
| Baselines and trend tracking | Needs stable result storage; JSON export covers it manually for now |
| GitHub Action and PR comments | Depends on baselines to report only new issues |
| SARIF output | Matters mainly for CI and code scanning, which come with the Action |
| Testing, Build & dependencies, Documentation & naming rule packs | Keeps the MVP rule set focused and well documented |
| Multi-repo / org view | Decided against for now: one repo per run |
| Public rule catalog website | Decided against for now: `explain` covers it in the CLI |
| LLM-assisted review | Decided against for now |

## Decisions and open questions

**Decisions made**

| Decision | Choice |
| --- | --- |
| Audience | Individual developers leveling up, and team leads auditing codebases |
| Engine | Own engine (taxonomy, scoring, guidance), leaning on detekt and ktlint for analysis |
| LLM review | Not included |
| Analysis depth | Deep mode in the MVP, with fast-mode fallback |
| Android/Compose | In the MVP |
| Repos per run | One |
| Public rule catalog site | Not included; guidance ships in the CLI and reports |

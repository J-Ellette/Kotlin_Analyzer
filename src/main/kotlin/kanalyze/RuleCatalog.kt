package kanalyze

object RuleCatalog {
    private val kotlinDocs = listOf("https://kotlinlang.org/docs/")

    val rules: List<Rule> = buildList {
        fun addRule(
            id: String,
            title: String,
            category: Category,
            severity: Severity,
            pattern: String?,
            message: String,
            before: String,
            after: String,
            why: String,
            effort: Effort = Effort.SMALL,
            requires: Requirement = Requirement.FAST,
            source: String = "custom",
            autoFixable: Boolean = false,
            references: List<String> = kotlinDocs
        ) {
            add(
                Rule(
                    id, title, category, severity, source, requires, effort,
                    pattern?.let { Regex(it) }, message, why, before, after,
                    listOf("Review the flagged code and confirm the suggested change preserves behavior.",
                        "Apply the change and run the module's tests."),
                    references, autoFixable
                )
            )
        }

        addRule("KA-IDIOM-001", "Redundant Boolean comparison", Category.IDIOMATIC, Severity.MINOR,
            "\\b([A-Za-z_][A-Za-z0-9_]*)\\s*==\\s*true\\b",
            "{symbol} is compared explicitly with true", "if (enabled == true) run()", "if (enabled) run()",
            "Kotlin Boolean values can be used directly in conditions; the comparison adds noise.")
        addRule("KA-IDIOM-002", "Mutable declaration", Category.IDIOMATIC, Severity.MINOR,
            "^\\s*var\\s+([A-Za-z_][A-Za-z0-9_]*)\\s*=",
            "{symbol} is declared mutable", "var name = \"Ada\"", "val name = \"Ada\"",
            "Unnecessary mutability makes state harder to reason about. Use val when the reference is not reassigned.")
        addRule("KA-IDIOM-003", "Explicit null comparison", Category.IDIOMATIC, Severity.MINOR,
            "\\b([A-Za-z_][A-Za-z0-9_]*)\\s*!=\\s*null",
            "{symbol} uses an explicit null check", "if (value != null) value.length", "value?.length",
            "Safe calls and Kotlin null-aware operators make nullable intent clearer and reduce branching.")
        addRule("KA-IDIOM-004", "Java-style getter", Category.IDIOMATIC, Severity.MINOR,
            "^\\s*fun\\s+get([A-Z][A-Za-z0-9_]*)\\s*\\(\\s*\\)\\s*:",
            "{symbol} exposes a Java-style getter", "fun getName(): String = name", "val name: String get() = field",
            "Kotlin properties communicate accessors idiomatically and work naturally with property syntax.")
        addRule("KA-IDIOM-005", "Java-style setter", Category.IDIOMATIC, Severity.MINOR,
            "^\\s*fun\\s+set([A-Z][A-Za-z0-9_]*)\\s*\\(",
            "{symbol} exposes a Java-style setter", "fun setName(value: String) { name = value }", "var name: String",
            "A Kotlin property is clearer than a Java-style setter and supports standard property access.")
        addRule("KA-IDIOM-006", "Nested scope function", Category.IDIOMATIC, Severity.MINOR,
            "\\.\\s*(let|run|also|apply|with)\\s*\\{[^{}]*\\.\\s*(let|run|also|apply|with)\\s*\\{",
            "{symbol} nests scope functions", "user?.let { it.address?.let { a -> use(a) } }",
            "val address = user?.address\nif (address != null) use(address)",
            "Deeply nested scope functions obscure receiver identity and control flow.")
        addRule("KA-IDIOM-007", "Long boolean expression", Category.IDIOMATIC, Severity.MINOR,
            "\\b(if|while)\\s*\\([^)]*(?:&&|\\|\\|)[^)]*(?:&&|\\|\\|)[^)]*\\)",
            "{symbol} contains a compound condition", "if (active && valid && ready) run()", "if (canRun) run()",
            "Naming a complex condition gives it meaning and makes the branch easier to review.")
        addRule("KA-IDIOM-008", "Not-equals null branch", Category.IDIOMATIC, Severity.MINOR,
            "\\b([A-Za-z_][A-Za-z0-9_]*)\\s*==\\s*null\\s*\\)\\s*else",
            "{symbol} handles the non-null branch indirectly", "if (value == null) return else use(value)",
            "if (value != null) use(value) else return",
            "Prefer expressing the branch around the value you use; it keeps null handling direct.")
        addRule("KA-IDIOM-009", "String concatenation", Category.IDIOMATIC, Severity.INFO,
            "\"[^\"\\n]*\"\\s*\\+\\s*[A-Za-z_][A-Za-z0-9_]*",
            "{symbol} builds a string with concatenation", "\"Hello, \" + name", "\"Hello, \$name\"",
            "String templates are easier to scan and avoid accidental precedence issues.", effort = Effort.TRIVIAL)
        addRule("KA-IDIOM-010", "Redundant explicit type", Category.IDIOMATIC, Severity.INFO,
            "^\\s*(val|var)\\s+([A-Za-z_][A-Za-z0-9_]*)\\s*:\\s*(String|Int|Long|Boolean)\\s*=\\s*(\"[^\"]*\"|\\d+|true|false)\\s*$",
            "{symbol} has an obvious explicit type", "val count: Int = 3", "val count = 3",
            "When the initializer makes a simple type obvious, inference can reduce noise.", effort = Effort.TRIVIAL)

        addRule("KA-NULL-001", "Not-null assertion", Category.NULL_SAFETY, Severity.MAJOR,
            "\\b([A-Za-z_][A-Za-z0-9_]*)!!",
            "{symbol} uses !!", "val name = user!!.name", "val name = user?.name ?: return",
            "A not-null assertion converts uncertainty into a runtime exception. Handle the absent value explicitly.")
        addRule("KA-NULL-002", "Unsafe cast", Category.NULL_SAFETY, Severity.MAJOR,
            "\\b([A-Za-z_][A-Za-z0-9_]*)\\s+as\\s+([A-Za-z_][A-Za-z0-9_.<>?]*)",
            "{symbol} uses an unchecked cast", "val item = value as String", "val item = value as? String ?: return",
            "An unsafe cast throws when the runtime type differs. Use a safe cast and handle failure.")
        addRule("KA-NULL-003", "Late initialization", Category.NULL_SAFETY, Severity.MINOR,
            "\\blateinit\\s+var\\s+([A-Za-z_][A-Za-z0-9_]*)",
            "{symbol} is a lateinit mutable property", "lateinit var service: Service", "private val service by lazy { Service() }",
            "lateinit can fail when accessed before initialization and hides lifecycle state. Prefer constructor injection or a safe delegated property.")
        addRule("KA-NULL-004", "Elvis with throw", Category.NULL_SAFETY, Severity.INFO,
            "\\?:\\s*throw\\s+(IllegalStateException|IllegalArgumentException)",
            "{symbol} uses an Elvis throw", "val id = input ?: throw IllegalStateException()", "val id = requireNotNull(input)",
            "Standard precondition helpers make the null contract concise and consistent.", effort = Effort.TRIVIAL)
        addRule("KA-NULL-005", "Nullable collection assertion", Category.NULL_SAFETY, Severity.MAJOR,
            "\\b([A-Za-z_][A-Za-z0-9_]*)\\?\\.([A-Za-z_][A-Za-z0-9_]*)\\(\\)!!",
            "{symbol} asserts a nullable call result", "items?.firstOrNull()!!", "items?.firstOrNull() ?: return",
            "A nullable call followed by !! still crashes on an empty or absent result.")
        addRule("KA-NULL-006", "Platform type assignment", Category.NULL_SAFETY, Severity.MAJOR,
            "\\bval\\s+([A-Za-z_][A-Za-z0-9_]*)\\s*=\\s*[A-Z][A-Za-z0-9_]*\\(.*\\)\\.[A-Za-z_][A-Za-z0-9_]*\\s*$",
            "{symbol} may receive a Java platform type", "val name = javaUser.name", "val name: String? = javaUser.name",
            "Java platform types do not encode nullability. Declare an explicit nullable or non-null Kotlin type and validate the boundary.",
            requires = Requirement.DEEP)
        addRule("KA-NULL-007", "Nullable value returned as non-null", Category.NULL_SAFETY, Severity.MAJOR,
            "^\\s*return\\s+([A-Za-z_][A-Za-z0-9_]*)!!",
            "{symbol} returns a forced non-null value", "return result!!", "return result ?: return fallback",
            "Returning an asserted value transfers a hidden crash risk to every caller.")
        addRule("KA-NULL-008", "Unchecked generic cast", Category.NULL_SAFETY, Severity.MAJOR,
            "\\b([A-Za-z_][A-Za-z0-9_]*)\\s+as\\s+([A-Za-z_][A-Za-z0-9_]*<[^>]+>)",
            "{symbol} casts to a generic type", "value as List<String>", "value.filterIsInstance<String>()",
            "Generic type arguments are erased at runtime, so this cast may not validate the data you expect.")

        addRule("KA-COR-001", "Global coroutine scope", Category.COROUTINES, Severity.CRITICAL,
            "\\bGlobalScope\\.(launch|async)",
            "{symbol} launches work in GlobalScope", "GlobalScope.launch { refresh() }", "viewModelScope.launch { refresh() }",
            "GlobalScope detaches work from a lifecycle and makes cancellation and failure handling difficult.")
        addRule("KA-COR-002", "Blocking sleep in coroutine", Category.COROUTINES, Severity.MAJOR,
            "\\bThread\\.sleep\\s*\\(",
            "{symbol} blocks a thread with Thread.sleep", "Thread.sleep(1000)", "delay(1000)",
            "Blocking sleep occupies a thread instead of suspending, reducing coroutine scalability.",
            requires = Requirement.DEEP)
        addRule("KA-COR-003", "Swallowed cancellation", Category.COROUTINES, Severity.CRITICAL,
            "catch\\s*\\(\\s*(?:[A-Za-z_][A-Za-z0-9_]*\\s*:\\s*)?CancellationException",
            "{symbol} catches CancellationException", "catch (e: CancellationException) { log(e) }",
            "catch (e: CancellationException) { throw e }",
            "Swallowing cancellation breaks structured concurrency and can leave work running after its owner is cancelled.")
        addRule("KA-COR-004", "Run blocking work on default dispatcher", Category.COROUTINES, Severity.MAJOR,
            "withContext\\s*\\(\\s*Dispatchers\\.Default\\s*\\)\\s*\\{[^{}]*(?:\\.read\\(|\\.write\\(|execute\\()",
            "{symbol} appears to run blocking I/O on Dispatchers.Default", "withContext(Dispatchers.Default) { file.readText() }",
            "withContext(Dispatchers.IO) { file.readText() }",
            "Blocking I/O can starve the CPU dispatcher. Use an I/O dispatcher for blocking operations.")
        addRule("KA-COR-005", "Hard-coded dispatcher", Category.COROUTINES, Severity.MINOR,
            "\\bDispatchers\\.(IO|Default)\\b",
            "{symbol} directly depends on a global dispatcher", "withContext(Dispatchers.IO) { work() }",
            "withContext(dispatcherProvider.io) { work() }",
            "Injecting dispatchers makes coroutine behavior deterministic in tests and easier to configure.")
        addRule("KA-COR-006", "Coroutine builder in suspend function", Category.COROUTINES, Severity.MINOR,
            "suspend\\s+fun\\s+([A-Za-z_][A-Za-z0-9_]*)[^\\n]*\\b(GlobalScope|CoroutineScope\\([^)]*\\))",
            "{symbol} creates a detached coroutine scope", "suspend fun load() = CoroutineScope(Dispatchers.IO).launch { fetch() }",
            "suspend fun load() = fetch()",
            "A suspend function should usually call suspend work directly and preserve its caller's structured scope.")
        addRule("KA-COR-007", "Blocking future wait", Category.COROUTINES, Severity.MAJOR,
            "\\.join\\(\\)|\\.get\\(\\)",
            "{symbol} may block while waiting for asynchronous work", "future.get()", "future.await()",
            "Blocking waits tie up a thread; use a suspending await API when working in coroutine code.",
            requires = Requirement.DEEP)
        addRule("KA-COR-008", "Coroutine exception handler", Category.COROUTINES, Severity.MINOR,
            "\\bCoroutineExceptionHandler\\b",
            "{symbol} defines a coroutine exception handler", "CoroutineExceptionHandler { _, error -> log(error) }",
            "try { operation() } catch (error: ExpectedException) { recover(error) }",
            "A global coroutine handler is a last-resort boundary, not a substitute for handling expected failures at the call site.")

        addRule("KA-STRUCT-001", "Long function", Category.STRUCTURE, Severity.MAJOR,
            null, "{symbol} is longer than 60 non-blank lines", "fun process() { /* many statements */ }",
            "fun process() { validate(); persist(); notify() }",
            "Long functions accumulate responsibilities and are harder to test. Extract cohesive operations.",
            effort = Effort.REFACTOR)
        addRule("KA-STRUCT-002", "Long class", Category.STRUCTURE, Severity.MAJOR,
            null, "{symbol} is longer than 300 non-blank lines", "class Coordinator { /* many responsibilities */ }",
            "class Coordinator { /* focused responsibility */ }",
            "Large classes tend to couple unrelated behavior. Split responsibilities behind focused types.",
            effort = Effort.REFACTOR)
        addRule("KA-STRUCT-003", "Deep nesting", Category.STRUCTURE, Severity.MAJOR,
            null, "{symbol} is nested more than four blocks deep", "if (a) { if (b) { if (c) { work() } } }",
            "if (!a || !b || !c) return\nwork()",
            "Deep nesting makes the happy path difficult to follow. Use guard clauses or extract a function.",
            effort = Effort.SMALL)
        addRule("KA-STRUCT-004", "Magic number", Category.STRUCTURE, Severity.MINOR,
            "\\b(?:[2-9][0-9]{2,}|[2-9][0-9]*|[1-9][0-9]+)\\b",
            "{symbol} contains a numeric literal that may need a name", "if (retryCount > 3) ...",
            "private const val MAX_RETRIES = 3",
            "Named constants explain intent and make policy changes safer.", effort = Effort.TRIVIAL)
        addRule("KA-STRUCT-005", "High parameter count", Category.STRUCTURE, Severity.MINOR,
            null, "{symbol} has more than six parameters", "fun create(a: A, b: B, c: C, d: D, e: E, f: F, g: G)",
            "fun create(input: CreateRequest)",
            "Many parameters make call sites error-prone and often indicate a cohesive request object is missing.")
        addRule("KA-STRUCT-006", "Public visibility on declaration", Category.STRUCTURE, Severity.INFO,
            "^\\s*public\\s+(fun|class|val|var|interface|object)\\b",
            "{symbol} declares visibility as public explicitly", "public fun load() = Unit", "fun load() = Unit",
            "Public is Kotlin's default visibility; omitting it keeps declarations concise.", effort = Effort.TRIVIAL)
        addRule("KA-STRUCT-007", "TODO marker", Category.STRUCTURE, Severity.INFO,
            "\\bTODO\\s*\\(",
            "{symbol} contains an unfinished TODO marker", "TODO(\"implement\")", "Implement the behavior or track it in an issue",
            "Untracked TODOs can hide incomplete behavior; resolve or link them to planned work.", effort = Effort.TRIVIAL)
        addRule("KA-STRUCT-008", "Empty catch block", Category.STRUCTURE, Severity.MAJOR,
            "catch\\s*\\([^)]*\\)\\s*\\{\\s*}",
            "{symbol} ignores an exception", "catch (e: IOException) {}", "catch (e: IOException) { logger.warn(\"Load failed\", e) }",
            "Silently ignoring failures makes broken behavior difficult to diagnose.")

        addRule("KA-ANDROID-001", "Context retained in ViewModel", Category.ANDROID_COMPOSE, Severity.CRITICAL,
            "class\\s+([A-Za-z_][A-Za-z0-9_]*ViewModel)\\s*\\([^)]*\\bContext\\b",
            "{symbol} receives an Android Context", "class HomeViewModel(private val context: Context)",
            "class HomeViewModel(private val repository: HomeRepository)",
            "A ViewModel can outlive an Activity; retaining its Context can leak the UI lifecycle.",
            requires = Requirement.DEEP)
        addRule("KA-ANDROID-002", "Context retained in companion", Category.ANDROID_COMPOSE, Severity.CRITICAL,
            "companion\\s+object\\s*\\{[^}]*\\b(?:val|var)\\s+\\w+\\s*:\\s*Context",
            "{symbol} stores a Context in a companion object", "companion object { lateinit var context: Context }",
            "Pass Context to the operation that needs it, or use an application-scoped dependency.",
            "Static Context references can keep an Activity alive indefinitely.", requires = Requirement.DEEP)
        addRule("KA-ANDROID-003", "Lifecycle-unaware flow collection", Category.ANDROID_COMPOSE, Severity.MAJOR,
            "\\.collect\\s*\\{",
            "{symbol} collects a Flow directly", "flow.collect { state = it }",
            "flowWithLifecycle(lifecycle).collect { state = it }",
            "UI collection should stop when its lifecycle is inactive to avoid unnecessary work and stale updates.",
            requires = Requirement.DEEP)
        addRule("KA-ANDROID-004", "Side effect in composable body", Category.ANDROID_COMPOSE, Severity.MAJOR,
            "@Composable\\s+fun\\s+([A-Za-z_][A-Za-z0-9_]*)[^\\n]*\\{\\s*(?:viewModel\\.)?\\w+\\(\\)",
            "{symbol} calls an operation directly from a composable body", "@Composable fun Screen() { loadData() }",
            "@Composable fun Screen() { LaunchedEffect(Unit) { loadData() } }",
            "Composable functions can recompose; side effects belong in effect APIs with explicit keys.")
        addRule("KA-ANDROID-005", "Missing remember for mutable state", Category.ANDROID_COMPOSE, Severity.MINOR,
            "mutableStateOf\\(",
            "{symbol} creates mutable state without remember", "val count = mutableStateOf(0)",
            "val count = remember { mutableStateOf(0) }",
            "State created directly during composition is recreated on recomposition unless remembered.")
        addRule("KA-ANDROID-006", "Compose modifier parameter position", Category.ANDROID_COMPOSE, Severity.INFO,
            "@Composable\\s+fun\\s+\\w+\\([^)]*=\\s*[^,]+,\\s*modifier\\s*:",
            "{symbol} places modifier after an optional parameter",
            "@Composable fun Card(title: String, enabled: Boolean = true, modifier: Modifier = Modifier)",
            "@Composable fun Card(title: String, modifier: Modifier = Modifier, enabled: Boolean = true)",
            "Place Modifier after required parameters and before optional parameters to follow Compose call-site conventions.",
            effort = Effort.TRIVIAL)
        addRule("KA-ANDROID-007", "Main-thread blocking call", Category.ANDROID_COMPOSE, Severity.MAJOR,
            "\\b(Thread\\.sleep|runBlocking)\\s*\\(",
            "{symbol} may block the UI thread", "runBlocking { repository.load() }",
            "lifecycleScope.launch { repository.load() }",
            "Blocking the main thread causes jank and can trigger application-not-responding errors.")
        addRule("KA-ANDROID-008", "View retained in ViewModel", Category.ANDROID_COMPOSE, Severity.CRITICAL,
            "class\\s+([A-Za-z_][A-Za-z0-9_]*ViewModel)\\s*\\([^)]*\\b(View|Activity|Fragment)\\b",
            "{symbol} receives a UI lifecycle object", "class FormViewModel(private val view: View)",
            "class FormViewModel(private val formRepository: FormRepository)",
            "View and lifecycle objects must not outlive their owner; expose state and events instead.")
        addRule("KA-ANDROID-009", "State collection without lifecycle", Category.ANDROID_COMPOSE, Severity.MAJOR,
            "\\bcollectAsState\\s*\\(",
            "{symbol} collects state without lifecycle awareness", "state.collectAsState()",
            "state.collectAsStateWithLifecycle()",
            "Lifecycle-aware collection pauses work while the UI is stopped.")
        addRule("KA-ANDROID-010", "Remembered derived value", Category.ANDROID_COMPOSE, Severity.INFO,
            "remember\\s*\\{\\s*derivedStateOf",
            "{symbol} uses derivedStateOf", "remember { derivedStateOf { items.size } }",
            "Keep derived state only when it prevents meaningful recomposition work.",
            "derivedStateOf adds overhead and is unnecessary for cheap calculations.", effort = Effort.TRIVIAL)
        addRule("KA-ANDROID-011", "Mutable state exposed from ViewModel", Category.ANDROID_COMPOSE, Severity.MAJOR,
            "\\bval\\s+\\w+\\s*=\\s*MutableStateFlow",
            "{symbol} exposes a mutable StateFlow", "val state = MutableStateFlow(0)",
            "private val _state = MutableStateFlow(0)\nval state = _state.asStateFlow()",
            "Exposing a mutable flow lets callers modify state outside its owner.")
        addRule("KA-ANDROID-012", "Composable missing modifier", Category.ANDROID_COMPOSE, Severity.INFO,
            "@Composable\\s+fun\\s+\\w+\\([^)]*\\)\\s*\\{",
            "{symbol} composable has no Modifier parameter", "@Composable fun ProfileCard() { ... }",
            "@Composable fun ProfileCard(modifier: Modifier = Modifier) { ... }",
            "A Modifier parameter lets callers control layout and interaction compositionally.",
            effort = Effort.TRIVIAL)
        addRule("KA-ANDROID-013", "LaunchedEffect without key", Category.ANDROID_COMPOSE, Severity.MINOR,
            "\\bLaunchedEffect\\s*\\(\\s*Unit\\s*\\)",
            "{symbol} launches an effect with a constant key", "LaunchedEffect(Unit) { load(id) }",
            "LaunchedEffect(id) { load(id) }",
            "Effect keys should include values that determine the work so effects restart when inputs change.")
        addRule("KA-ANDROID-014", "Global application state", Category.ANDROID_COMPOSE, Severity.MAJOR,
            "object\\s+[A-Za-z_][A-Za-z0-9_]*\\s*\\{[^}]*\\b(?:Context|View|Activity)\\b",
            "{symbol} may store Android lifecycle state globally", "object AppState { lateinit var activity: Activity }",
            "Use lifecycle-scoped dependency injection and pass only the minimal value needed.",
            "Global UI state can leak activities and makes ownership unclear.", requires = Requirement.DEEP)
        addRule("KA-ANDROID-015", "Unstable mutable collection parameter", Category.ANDROID_COMPOSE, Severity.MINOR,
            "@Composable\\s+fun\\s+\\w+\\([^)]*:\\s*MutableList<",
            "{symbol} accepts a mutable collection in a composable", "@Composable fun Items(items: MutableList<Item>)",
            "@Composable fun Items(items: List<Item>)",
            "Mutable parameters make recomposition stability harder to determine and expose unnecessary mutation.")
        addRule("KA-ANDROID-016", "State hoisting candidate", Category.ANDROID_COMPOSE, Severity.INFO,
            "@Composable\\s+fun\\s+\\w+\\([^)]*\\)\\s*\\{[^}]*mutableStateOf",
            "{symbol} owns mutable UI state internally", "@Composable fun Counter() { var count by remember { mutableStateOf(0) } }",
            "@Composable fun Counter(count: Int, onCountChange: (Int) -> Unit)",
            "Hoisting state lets callers coordinate UI behavior and makes the component easier to reuse.")
        addRule("KA-SUPPRESS-001", "Suppression without reason", Category.STRUCTURE, Severity.MINOR,
            null, "{symbol}", "@Suppress(\"KA-NULL-001\")",
            "@Suppress(\"KA-NULL-001\") // Required: legacy API contract",
            "Suppressions without rationale hide findings from future review.", effort = Effort.TRIVIAL,
            references = listOf("https://kotlinlang.org/docs/annotations.html"))
    }

    private val byId = rules.associateBy { it.id }

    fun find(id: String): Rule? = byId[id.uppercase()]
}

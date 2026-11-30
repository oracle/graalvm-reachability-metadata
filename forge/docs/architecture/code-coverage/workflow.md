# AR-code-coverage-improvement: Code coverage improvement workflow

This workflow is getting its own spec. What follows is the current design in one
document — behavior and architecture together — so it
can be cited while it is worked on. A later change splits it the way the rest of
Forge is split: what the workflow must do into the functional spec, the engine
that runs it into [workflows.md](../workflows.md), and the driver that prepares it
into [drivers.md](../drivers.md). Until then, treat the two declarations here as one
component's documentation rather than as a settled behavior contract.

Code coverage improvement is a planned Forge workflow
(§AR-forge-workflow-system) for increasing how much of an already-supported
library's API and runtime behavior is exercised by generated tests. It is separate from dynamic-access coverage:
dynamic-access workflows target calls that require reachability metadata,
while this workflow targets the broader library API surface even when the
executed code has no dynamic-access signal.

## 1. Purpose

The workflow exists because dynamic-access coverage can rise while ordinary
library code coverage remains weak. A test suite can exercise enough
reflection, resource, proxy, JNI, or serialization paths to improve metadata
confidence without exercising the wider public API behavior that maintainers
expect from a useful support test.

The intent is to add or improve tests for libraries that are already present in
the reachability repo. The generated tests should drive realistic public API
usage across the library, not only the calls that appear in a dynamic-access
report. JaCoCo is the sole coverage metric. GraalVM PGO profiles — sampled
stacks and instrumented counters — and the Native Image static call graph
provide a later, separate navigation signal that shows an agent how current
execution diverges from JaCoCo-uncovered internal library methods; profile
evidence never changes a coverage result.

The benchmark's naive baseline arm (§AR-code-coverage-benchmarking.3) runs
this same pipeline with the guidance disabled: shared preparation,
measurement, and publication, but a bare prompt and no guided tail. Everything
this document describes beyond that shared loop — unlock-ranked API targets,
receiver-obtainability filtering, the deep phase, native metadata, and
finalization — is the treatment the benchmark measures against the baseline
(§FS-code-coverage-benchmarking.7).

## 2. Scope

The workflow targets supported libraries with an existing test suite in the
repo. It may also run after a new-library or version-update workflow has
produced a passing test suite, but its own work product is broader API coverage
for a library that is already represented locally.

The initial automation entry point should be a Rhei workspace template for one
GitHub issue labeled `code-coverage-improvement`. The operator launcher
validates exactly one Maven coordinate from the issue title and passes that
coordinate into the template. Conversion consumes the supplied coordinate,
verifies that the library is already represented locally, creates or reuses a
per-issue worktree, and generates bounded Rhei tasks for preparation, inventory,
coverage generation, validation, discovery, finalization, and publication.

The operator entry point validates the coverage host requirements before its
first GitHub query (§FS-forge-host-requirements). It also requires GitHub CLI
2.39.0 or newer, the minimum validated version for the `projectItems` status
payload from which eligibility is read. It then considers
only open, unassigned, unblocked `code-coverage-improvement` issues in Project
status `Todo`, drains `high-priority`, then `priority`, then normal work, and
selects the newest issue number within a tier. It reads that issue's title,
requires exactly one coordinate, and requires the coordinate's literal
`tests/src/<group>/<artifact>/<version>` directory before invoking Rhei. If any
validation fails or no issue is eligible, it creates no workspace. Otherwise it
passes the validated coordinate into the required
`code-coverage-<issue_number>` workspace and immediately executes it in the
foreground with Rhei's browser dashboard enabled, preserving the terminal TUI
and all ordinary run output.

That worktree's branch is created from the HEAD of the source checkout, never
from `origin/master`. Measurement resolves this workflow's own helpers from the
issue worktree, so basing it on a commit that predates them fails the
measurement steps outright rather than degrading gracefully.

The instantiated workspace directory must be named
`code-coverage-<issue_number>`. Rhei qualifies `{task_id}` with the workspace
directory name, so that name decides where every task's output is expected,
while the task bodies name those artifacts from `issue_number`. Any other
directory name makes the two disagree: the agent is told one path and the
output-existence check reads another, and the task stalls in a non-terminal
state after an agent that exited zero. Runs that must not collide — a second
model, agent, or pass budget on one library — separate themselves by parent
directory, and their published branches by the model the head branch already
names and by the publication ID it carries, never by renaming the workspace. A
workspace under a parent directory must also set `workspace_path`, since the
cover states tell the agent where to resolve artifacts from and that path is no
longer derivable from `work_subdir` alone.

Restart a run by re-instantiating the workspace, never with `rhei reset`. Reset
rewrites every task to the state machine's single initial state, `prepared`,
while this workflow's measured tasks declare their own entry states —
`api-measure`, `deep-measure`, `reviewed-prepared`. A reset workspace therefore
runs both coverage loops as one generic pipeline pass each: an agent is spawned,
the task reaches `completed`, and no measurement program ever runs. The run
produces no JaCoCo report, no ranked prompt, and no coverage figure, yet reports
every task terminal — and publication will happily open a pull request for it.

Cover states name the Gradle invocation rather than leaving the agent to infer it: a cover
session runs one Gradle task, the `codeCoverageTest` measurement runs, inside the issue
worktree with `-Pcoordinates=<coordinate>`; it compiles and runs the coverage suite alone, the
same command the naive prompt hands its agent. The session writes every test before its first
run and reruns until the suite passes; as a last resort it deletes a test it wrote that cannot
pass on the JVM, and repairs rather than deletes one an earlier session left. Measurement alone
judges a pass, so running the regular suite too spends the pass on failures that cannot change
its result. Spotless stays with finalization (§AR-code-coverage-improvement.5): `-Pcoordinates`
does not scope it, so each call walks the whole repository. An unscoped invocation configures
every library for hours and never compiles the suite; `--no-daemon` pays that on every call.
Naming the command is harness usage, not coverage guidance, so an arm that needs it stays
comparable to one that inferred the same form on its own.

The tests produced by this workflow must be a separate test suite from the
tests used to generate or validate reachability metadata. Code coverage tests
exist to exercise the whole practical library API; metadata-generation tests
exist to exercise dynamic-access behavior and validate native-image metadata.
The suites may target the same coordinate, but they must have separate
locations, metrics, and publication evidence so improving broad API coverage
does not change the meaning of metadata-generation coverage.

Generated code coverage tests are a tracked extension suite written under the
coordinate's literal
`tests/src/<group>/<artifact>/<version>/code-coverage-improvement` directory.
The operator launcher rejects a coordinate without that exact-version test
project before Rhei starts; it must not silently resolve another indexed test
project, because CI compiles the suite against the directory that owns it. The
issue must instead be retitled to a version with its own project. The workflow
may read the metadata-generation tests as context and nothing more: generated
tests never live in that suite, never extend or call into its classes, and
leave `src/test` untouched, so every coverage test class stands on its own.

The suite root must contain `src/test/java` and may contain
`src/test/resources` and a `suite.json` recording the true coordinate being
improved. It must not carry a metadata directory of its own. Reachability
metadata has exactly two homes in this repository, and the extension suite
contributes to the same two as every other test: entries a consumer needs go
to `metadata/<group>/<artifact>/<version>/reachability-metadata.json`, and
entries that exist only for the tests go to the test project's
`src/test/resources/META-INF/native-image/reachability-metadata.json`
(§root/FS-metadata.2.1, §root/FS-repository-functional-spec.5.1). The single-file
`reachability-metadata.json` format is the only one `native-image` loads here;
the legacy split-config files — `reflect-config.json`, `jni-config.json`,
`resource-config.json`, `serialization-config.json`, `proxy-config.json` — are
never used in this repository (§root/FS-metadata.1), so a native-image tracing
agent run that emits them has produced input to convert, not output to commit.
Which of the two homes an entry belongs to is not decided by hand: finalization
runs `splitTestOnlyMetadata` and the split is by the entry's own type
(§AR-code-coverage-improvement.5). The build maps the suite to a dedicated
`codeCoverage` source set with its own `codeCoverageTest` JVM task and a
combined `jacocoCodeCoverageReport`; `jacocoTestReport` stays the
regular-suite baseline. Native lanes opt in with
`-PincludeCodeCoverageSuite=true`, which widens the test source set for that
invocation because the plugin-managed native test binary is derived from it.
Ordinary metadata-generation and validation commands that omit the property
continue to use only their existing test source tree.

When an extension test exposes a real metadata gap, the fix belongs in the
shipped `metadata/`, and the test justifying it should be promoted into the
regular metadata-generation suite so the invariant "shipped metadata is
justified by always-run tests" holds; the extension suite remains an optional
breadth layer.
This workflow must not replace dynamic-access generation. It complements it:

- Dynamic-access workflows answer whether tests cover metadata-relevant calls.
- Code coverage improvement answers whether tests exercise the wider library
  API and runtime implementation.
- A PR may contain both improvements when a strategy deliberately chains the
  workflows, but each workflow must report its own metrics.

## 3. Components

The workflow is its own component because its intent, inputs, metrics, and
review evidence differ from dynamic-access coverage — it is its own queue
(§FS-forge-scope). It reuses Forge's normal driver, strategy, agent,
verification, metrics, and publication boundaries (§AR-forge-drivers), and is
split into deterministic utilities plus a workflow engine:

- **Rhei template and converter** — consumes one `code-coverage-improvement` issue,
  resolves the coordinate and worktree, and renders the executable task plan.
- **Workflow driver** — resolves the coordinate, existing metadata-generation
  test suite, separate code coverage test suite, strategy, metrics root, source
  context, and optional chunk state before constructing the workflow engine.
- **API inventory builder** — derives promptable API and behavior groups from
  the library artifact, sources, documentation, and upstream tests when
  available. Implemented deterministically from the library jar via `javap` in
  `forge/utility_scripts/code_coverage_api_inventory.py`.
- **Bytecode call-graph extractor** — reads the resolved library artifacts and
  emits every method and every call edge as CSV, using canonical identities
  shared with the identity model, plus each branching method's control-flow
  table (§AR-code-coverage-deep-navigation.1.3). Implemented with the JDK
  Class-File API in `forge/utility_scripts/java/CallGraphExtractor.java`, run
  through source launch so it needs no build step. It reads class files directly rather
  than parsing `javap` output, which keeps `invokedynamic` lambda targets and
  raw descriptors exact (§AR-code-coverage-improvement.4.1.1).
- **API target ranker** — orders JaCoCo-uncovered public entries by the amount of
  still-uncovered code each unlocks and renders the API-cover prompt, filling it
  to the cap. Implemented in `forge/utility_scripts/code_coverage_api_rank.py`.
  It reuses the cached call graph and recomputes reachable sets each iteration
  against the shrinking universe (§AR-code-coverage-improvement.4.1.1).
- **JVM coverage validator** — runs Java compilation and JVM tests under JaCoCo,
  joins exact JaCoCo identities with the API inventory, and writes the public
  API baseline and post-iteration reports. Implemented in
  `forge/utility_scripts/code_coverage_validate.py`, driving the existing
  `compileTestJava`/`javaTest`/`jacocoTestReport` harness tasks.
- **JaCoCo evidence parser** — normalizes every method in the tested library's
  JaCoCo XML into an exact identity, covered/uncovered status, and source
  evidence shared by the public API validator and deep analyzer. Implemented in
  `forge/utility_scripts/code_coverage_jacoco.py`. It never uses arity-only
  identities to decide coverage.
- **Native metadata preparer** — runs once after the API-cover loop and before
  PGO discovery: generates reachability metadata and repairs it with the Codex
  `fix-missing-reachability-metadata` skill until a Native Image test passes, so
  the PGO builds succeed. Once, rather than per iteration, is the point:
  the deep phase makes six collections — one baseline and five post-iteration
  reports — and each would otherwise have to rediscover and repair the same
  metadata gaps. The public JaCoCo phase stays JVM-only for the same reason, and
  the deep phase's Native Image builds include the extension suite
  (`-PincludeCodeCoverageSuite=true`), which is what makes valid metadata a
  precondition. Supplemental configs the suite needs live in its suite-local
  `code-coverage-improvement/metadata/` directory, applied on the include lane
  and promotion candidates for `metadata/`. A failed `generateMetadata` stops
  immediately instead of validating or repairing stale metadata; when repair
  exhausts its budget the run is flagged `needsHumanIntervention` so the reviewed
  Rhei task routes to a human. Implemented in
  `forge/utility_scripts/code_coverage_prepare_native_metadata.py`.
- **Native Image deep-path analyzer** — builds the deep target universe
  (§AR-code-coverage-improvement.4.2) from exact JaCoCo library methods,
  restricted to the methods the resolved library jars declare via
  `--library-methods`, joins it with the analysis call-tree CSV graph, and uses
  the `.iprof` — sampled stacks and instrumented counters — with the
  extractor's control-flow table only to navigate its JaCoCo-uncovered targets
  (§AR-code-coverage-deep-navigation). It
  retains every record in JSON and emits compact `Observed` /
  `Uncovered paths` Markdown capped at 100 methods. Implemented in
  `forge/utility_scripts/code_coverage_profile_report.py`; the profiled image
  and call-tree CSVs are produced by the `nativeTestPGOSampling` and
  `runNativeTestPGO` harness tasks (`--pgo-instrument --pgo-sampling
  -H:PGOSamplingPeriodMicros=<micros> -H:+PGOCallingContexts
  -H:+PrintAnalysisCallTree -H:PrintAnalysisCallTreeType=CSV`, the sampling
  period and calling contexts only on a toolchain that advertises them
  (§root/AR-test-harness); the run dumps the profile through
  `-XX:ProfilesDumpFile`). Profile `<`-chain contexts are leaf-first
  (`callee:bci<caller:bci`), so sampled stacks read right-to-left from the root.
- **Identity model** — normalizes API inventory, JaCoCo, call-tree CSV, and
  sampled-profile method identities in
  `forge/utility_scripts/code_coverage_model.py`.
- **Marginal-yield stop evaluator** — reads a phase's own report history, derives
  its per-pass yield series, and decides whether the phase has stopped producing
  coverage (§AR-code-coverage-improvement.4.3). Implemented in
  `forge/utility_scripts/code_coverage_stop.py` and shared by both measurement
  states, so the two phases cannot drift onto different rules. It records the
  decision on every pass, not only on the pass that stops a phase.
- **Target-state store** — measurement-owned attempt and rotation state carried
  in the discovery-report history; agents never author target state. Externally
  supplied schema-valid state files remain accepted at finalization.
- **Workflow engine** — owns prompt/command cycles, retries, target selection,
  JaCoCo progress comparison, path refresh, and terminal status.
- **Worker target** — the single `worker_agent` input drives every agent state,
  defaulting to `pi[high]:openai-codex/gpt-5.6-luna`. Rhei's target grammar
  carries the reasoning level in the mode bracket, not in the model string: a
  model written as `<model>:<thinking>` is parsed as a provider/model pair and
  silently resolves to a different model. The template therefore bundles a `pi`
  agent profile in its `settings.json` whose `high` and `xhigh` modes add
  `--thinking`, and publication reads the model and thinking level back out of
  the same target, using the model to name the head branch and rendering both in the pull
  request body (§AR-code-coverage-improvement.5). That profile replaces
  Rhei's built-in one outright rather than extending it, so it restates the
  `session` block as well: without it Rhei passes no `--session-dir`, cannot
  read back the agent's native transcript, and silently captures no per-state
  snapshot for a workflow whose every agent state is otherwise snapshotted.
- **Publication handoff** — publishes only PR-eligible runs after local
  CI-equivalent verification passes (§AR-forge-verification-publication-boundary).
  Implemented in `forge/git_scripts/publish_code_coverage_improvement.py`, which
  contributes this route's expected paths and descriptor to the shared branch
  publication pipeline (§AR-shared-publication-pipeline); the trusted
  `code-coverage-improvement` template in
  `.github/scripts/forge_pr_publisher/publisher.py` renders the body from the
  descriptor. The descriptor's timestamp is `generatedAt` in the finalization
  metrics rather than the wall clock, which is what makes a retried publication
  reuse one branch and one pull request instead of opening a second.


## 4. Coverage Model

The workflow has two ordered phases with separate targets, reports, and prompts.

JaCoCo is authoritative in both phases; PGO evidence never changes whether a
method is covered.

### 4.1 Public API entry coverage

The first phase covers the public user-callable API surface derived from the
library artifacts. It joins exact canonical method identities from the API
inventory with JVM JaCoCo method coverage. Overloads must remain distinct, and
an absent or ambiguous correlation must not inherit another method's status.

Each API-cover prompt contains only public API methods that the latest JaCoCo
report marks uncovered, at most 400 per pass. The cap is 400 rather than 200
because consumption tracks the supply of feasible targets: raising it moved a
measured run from +950 to +1082 covered methods and shifted the gain from
collateral coverage to targets the prompt actually named, with hits
concentrated in ranks 201-400. The agent must work across the
whole supplied batch through realistic public API usage and assertions, without
superficial coverage-only invocation. The phase runs for a fixed budget of
`coverage_iterations` passes and stops early when no public target remains
uncovered or when the pass yield collapses (§AR-code-coverage-improvement.4.3). The budget is deliberately a
constant rather than a function of the baseline uncovered count: scaling it made
phase length depend on how that count is defined, so redefining the report
summary silently halved it, and a constant cannot drift that way.

#### 4.1.1 Target selection by unlocked internal code

Public API entries are not equally valuable: some open up large amounts of
internal code, others only themselves. Selection therefore ranks entries by how
much still-uncovered code each one unlocks, and never by identifier order.
Ranking is advisory navigation; it never changes any method's JaCoCo status.

Ranking decides the **order** of the prompt, never its membership. Every
eligible uncovered public entry (§AR-code-coverage-improvement.4.1.2) remains a legitimate target, because
this phase is scored on public methods covered — an entry that reaches no
internal code is still an uncovered public method worth a test. Selection must
therefore fill the prompt to its cap whenever that many candidates exist.

The unlock universe is every still-uncovered library-owned method **with a body,
derived from the library bytecode**, public API entries included. Membership of
the entries themselves is what guarantees the previous paragraph, and it holds
**against every other pick**: a candidate's own bit is never subtracted by
another selection, so a body-carrying candidate always scores at least one and
can never be eliminated. Only a candidate that holds no bit at all can score
zero. That distinction is the whole contract here — being *reached* by a
selected entry is a static over-approximation, whereas the score is exact
execution, so an entry left out because something else statically reaches it is
an uncovered public method the prompt can no longer ask anyone to call.

Methods without a body are the sole zero: JaCoCo can never mark an abstract or
interface method covered, so it cannot be a target. Deriving the
universe from JaCoCo instead would be wrong here: a JaCoCo report contains only classes some test
loaded, so a JaCoCo-derived universe systematically omits the untouched code
this phase exists to open up. JaCoCo remains the sole coverage authority — the
bytecode decides which methods exist, JaCoCo decides which are covered, and any
universe method absent from the JaCoCo report counts as uncovered.

Note that this universe is deliberately **not** the same set as the deep phase's
target universe (§AR-code-coverage-improvement.4.2), which is JaCoCo-derived. The two lists serve different
jobs: this one ranks entries for selection, that one enumerates deep targets for
measurement.

Reachability comes from a static call graph built from the library bytecode, not
from the Native Image analysis call tree. The analysis call tree contains only
methods reachable in the built image, which excludes precisely the code no
current test reaches, and it costs a native build to obtain. Virtual and
interface calls are resolved by class-hierarchy analysis, so reachability
over-approximates; that is acceptable for ordering candidates and never used as
evidence of coverage.

Selection is a budgeted greedy maximum-coverage pass. It repeatedly takes the
uncovered public entry that unlocks the most universe methods not already
unlocked by an earlier pick, plus its own bit, then removes that entry's
reachable set from further consideration. Overlap subtraction is what orders
redundant overloads and delegating wrappers last without any special-casing:
once one member of a delegating family is picked, the rest unlock nothing new
and fall to their own single bit — last in the order, but still in the prompt,
because covering the caller is not the same as executing the callee. Ties break
on canonical id so selection is deterministic.

The call graph is a property of the library, so it is extracted once and cached
under `runtime/code-coverage/graph/` for the whole phase. Reachable sets are not
cached: the universe holds only still-uncovered methods, so it shrinks after
every pass and the bit layout moves with it. They are recomputed per iteration
from the cached graph, which is one linear pass over the condensation and cheap
next to the JaCoCo run that precedes it.

Selection cost weighting — preferring entries that are cheap for an agent to
construct — is deliberately not part of this contract. Parameter count is a poor
proxy for construction difficulty, and repeated-attempt state provides an
empirical signal instead.

#### 4.1.2 Target eligibility by receiver obtainability

Ranking orders candidates; eligibility decides which entries may become
candidates at all. A public method is only a legitimate prompt target when a
test can actually invoke it, and the `public` modifier alone does not establish
that. A public method on a class the test can never obtain an instance of is
unreachable from any test, no matter how much internal code it statically
unlocks.

An entry is eligible when one of the following holds:

- it is a public constructor, or a public static method — neither needs a
  receiver;
- its declaring type is **obtainable**;
- it overrides a method declared on an obtainable supertype. The test holds the
  supertype and dynamic dispatch lands in the implementation, so it never names
  the declaring class. This case carries the DSL implementation classes, whose
  interface declarations are abstract and therefore outside the unlock universe
  entirely — without this rule the only coverable member of such a pair is
  ineligible while the only eligible one has no body.

A type is obtainable when it has a public constructor, when it is the return
type of an eligible method (element type, if that return type is an array), or
when it is a supertype of an obtainable type — holding an instance permits every
supertype method call on it. The definition is a least fixed point over those
three rules, computed once per library from the same bytecode the call graph
comes from.

A type reachable only by an explicit downcast is **not** obtainable. Casting to
an internal implementation is not realistic public API usage, which the prompt
requires, and the cast's success is a runtime property no static rule
establishes. Type erasure is the known limitation of this definition: a generic
return type erases to its bound, so a type obtainable only as a generic element
is invisible here and is treated as not obtainable.

Ineligible entries stay in the coverage denominator. They are still library code
and still execute collaterally when a realistic test exercises the surrounding
subsystem; what they are not is something an agent can be asked to target.

### 4.2 Deep implementation coverage

The second phase starts only after public API coverage and native metadata
preparation. Its target universe has two parts: the library-owned methods
JaCoCo reports that are not public API inventory entries, and the inventory
entries JaCoCo reports uncovered when the API phase ends. JaCoCo remains the
sole coverage metric for both.

The second part exists because the API phase ends with public methods still
uncovered, and many are not entry points but methods library code calls. Left
out of the universe, they still sit on deep routes, which then cross them to
reach an internal method behind them; a measured h2 run ended its API phase
with 2,581 such methods that neither phase targeted. The set is read from the
deep phase's first report, the API/deep boundary
(§AR-code-coverage-improvement.5.1), and frozen for the rest of the phase: it
is part of the roster the phase's pass yield counts
(§AR-code-coverage-improvement.4.3) and its target states may name. What makes
a public method promptable here is the same frontier route as for an internal
one (§AR-code-coverage-deep-navigation.2), not receiver obtainability
(§AR-code-coverage-improvement.4.1.2). Its accounting does not move: it stays
an inventory entry in the run universe, and covering it counts toward the deep
phase's gain because that gain is the distance between checkpoints.

"Library-owned" is decided by the resolved library jars, not by the JaCoCo
report alone. A JaCoCo report covers every instrumented class on the test
runtime classpath, and a library that publishes a `test`-classifier artifact
puts its own unit tests there — in its own packages, so no package prefix
separates them. Taking the report at face value silently makes those tests deep
targets and inflates the denominator the phase reports. The universe is
therefore intersected with the method list the bytecode extractor writes for the
API phase (§AR-code-coverage-improvement.4.1.1), so both phases anchor to the same jars. Methods dropped this
way are counted as `nonLibraryMethodsExcluded`; when no method list is supplied
the report carries an explicit caveat instead of filtering silently.

Note that the corresponding Gradle behaviour is deliberately left alone:
`resolveTestedLibraryJars` matches artifacts by group and name without a
classifier, so JaCoCo analyses the `test` artifact too. Narrowing it there would
also narrow the repository's dynamic-access measurement, which may legitimately
need metadata for classes in that artifact. The workflow defends itself instead.

Navigation toward these targets — the evidence sources, routes, ranking, and
each target's miss classification — is specified in
§AR-code-coverage-deep-navigation. It steers the agent and orders the prompt;
it never changes a target's JaCoCo status.

The full JSON report retains every uncovered target with its attempt count,
JaCoCo evidence, graph status, rank, sampled context, and static path, for
finalization and audit. The prompt-facing target-id list holds at most 200
methods globally, run as group sessions (§AR-code-coverage-deep-navigation.4).
Measurement, not the agent, carries attempt state in the discovery-report
history: every target it prompted gets its attempt count incremented at the next
measurement, ranking prefers less-attempted targets, and covered targets leave
the uncovered set. No number of failed attempts retires a target: the count only
orders, so a target shown three times without coverage sorts behind every target
shown fewer times and returns to the prompt once those have had their turn. Each
still-uncovered target thus keeps getting its round, and no run leaves uncovered
targets it never showed again. The deep phase runs for the same fixed
`coverage_iterations` budget and stops early when no actionable target remains
or when the pass yield collapses (§AR-code-coverage-improvement.4.3), on the same rule and the same
thresholds as the API phase.

Sampled observations may be emitted as LCOV guidance for standard tooling. That
artifact contains positive sample counts only, is labeled guidance-only, and is
never used as a coverage result.

Coverage targets should describe behavior to exercise, not raw bytecode
addresses or dynamic-access call sites. Examples include untested public
builders, serializers, parsers, adapters, configuration branches, error
handling paths, and common object lifecycle operations. The API inventory is
emitted as compact JSON and Markdown under
`runtime/code-coverage/api-inventory/`; its canonical target `id` carries the
full method identity, and its class scope is the artifact's committed
`allowed-packages` in full (§root/FS-metadata).

The workflow should aim to cover the whole practical library API and internal
runtime surface over repeated runs. If the target set is too large for one PR,
the workflow may use chunks, but each chunk must persist enough target/exhaust
state for a later run to continue without redoing already completed, skipped,
or semantically impossible targets (§GOAL-maximize-library-coverage).

#### 4.2.1 Synthetic method attribution and route honesty

One lambda in source leaves three artifacts in bytecode: the enclosing method a
person wrote, the body the compiler extracts (`lambda$enclosing$0`), and the
class the image generator emits to implement the functional interface
(`Owner$$Lambda/0x…`). Only the first carries a name an agent can write a test
against.

Compiler-owned methods — extracted lambda bodies and access bridges — are
therefore never prompt targets. They stay in the deep universe and in the
coverage denominator, because JaCoCo reports them and JaCoCo is the sole
coverage authority; dropping them would raise the reported percentage without a
single new test. Their counts are reported as `deepSyntheticMethods` and
`deepSyntheticUncovered`, so the exclusion is visible rather than silent.

What those rows carried is attributed to the enclosing method instead: its
prompt entry states how many closures it owns and how many never execute, which
tells the agent that entering the method is not sufficient. The enclosing method
is resolved through the generated class — the caller of its constructor — rather
than by parsing the body name, which carries the enclosing name without its
parameter types and so cannot separate overloads. When the enclosing method is a
public API entry rather than a deep target, the note belongs to the API-cover
prompt (§AR-code-coverage-improvement.4.1.1); when it resolves to nothing, no note is emitted.

Route selection distinguishes two edges that the analysis dump renders alike. A
**creation** edge runs from the method that captures a closure to that closure's
body, and is synthesized where the dump links the body only to the generated
class; it is honest navigation, because calling the enclosing method is what
brings the body into play. A **dispatch** edge runs from a call on a functional
interface to every implementation the analysis considers possible; its receiver
was captured elsewhere and handed in, so the edge says nothing about what its
caller reaches. Dispatch edges remain in the graph, since removing them would
cut reachability, but they are not used to build routes. A target whose only
route was a dispatch edge falls back to a longer honest route, or to none, which
is where it belongs.

Prompt-facing paths render synthetic nodes as the method that creates them and
collapse consecutive nodes that render alike; the untranslated path is retained
in JSON. When a route reaches its target through a closure the enclosing method
hands to a scheduler or executor, the entry says so: the body then runs on
another thread, and a test that does not wait for it covers nothing.

Native Image factory stubs owned by
`com.oracle.svm.core.code.FactoryMethodHolder` render as the constructors they
stand for when the constructor derived from the factory return type and
parameters exists in the resolved library bytecode inventory. An unmatched
factory remains unchanged rather than naming a constructor the library does not
declare. Route distance and ranking use this translated semantic path: replacing
one factory with one constructor preserves distance, while an adjacent factory
and identical constructor collapse to one step. The raw Native Image path remains
in JSON beside the translated path for auditability.

This normalization is deliberately limited to verified factory stubs. Anonymous
class owners remain in their bytecode form, and assertion, mocking, container,
and existing-test frames receive no new display filtering here. Resolving those
frames requires provenance or ownership judgments that constructor identity does
not establish, so they are separate design decisions rather than heuristics
bundled into factory translation.

### 4.3 Marginal-yield early stop

Both phases stop before their budget when the last passes stop producing
coverage. A pass costs a full agent invocation and a full re-measurement, so the
question a phase must keep answering is not "is any target left" — targets are
almost always left — but "is the next pass worth what it costs".

A phase's **pass yield** is the number of universe methods JaCoCo newly reports
covered between two consecutive measurements of that phase, counted on the
phase's own roster. A phase stops when its two most recent passes each yielded
at least zero and fewer than ten methods, and it evaluates that rule only once
four passes have completed. The stop is a normal phase completion, not a
failure: the run continues into the next phase exactly as a spent budget does.
Only a completed cover-agent pass advances the yield series. When measurement
fails after writing a report, its fix state returns to the same logical
measurement iteration and overwrites that report; the repair retry contributes
no additional yield. A report the measurement program did not write does not
enter the series either: a cover agent that runs the measurement tooling on its
own writes reports the evaluator cannot tell from measured passes, and a
measured xhigh run lost thirteen of its fifteen API passes to two zero-yield
entries of that kind. Measurement therefore seals the report count it closes
with, and the next measurement sets aside every report beyond that seal before
it opens its iteration, so the recorded series holds exactly one report per
completed pass whatever the agent wrote in between.

Three properties of the rule are deliberate, and each is a correction of a rule
that looked reasonable and would have destroyed a measured run.

1. **The threshold counts methods, not percentage points.** One percentage point
   is 3.5 methods on a 347-method roster, 27 on commons-compress's 2688, and 70
   on kafka-streams' 7065 — the same rule would be twenty times stricter on a
   small library than on a large one. A percentage threshold of one point stops
   a measured unguided run after its fourth pass and discards 661 of the 920
   methods it went on to cover, because that run's dip was 23 and 39 methods:
   negligible against 7065, and far above any absolute floor worth setting.
2. **A window of two, not three.** Pass yields oscillate — a measured deep phase
   ran 6, 47, 7, 24, 2, 8, 10 — so a single mediocre pass resets a longer
   streak. Requiring three consecutive low passes never fires on any measured
   run, at any threshold in this range, which makes it a rule that cannot act.
3. **A negative delta counts as zero yield.** Losing coverage means the cover
   agent produced no net coverage gain. Clamping the delta to zero keeps the
   recorded series non-negative and counts that pass as low yield.

The floor of four passes exists for the opposite failure. A measured deep pass
once yielded nothing at all because the whole pass went to a missing dependency,
and the two passes after it yielded 202 and 152; without a floor a two-pass
window can end a run on an environment fault before the phase has begun. The
floor makes the rule ignore a broken opening rather than repair it, which is the
correct scope here — repair belongs to preparation — but it means a run broken
early still spends its budget.

Threshold, window and floor are workflow inputs rather than constants, because
one saturating library is thin evidence for any of the three. Each measurement
therefore records the phase's full yield series and its stop decision to a
`stop-decision.json` next to that phase's reports, whether or not the rule
fired, and finalization carries both phases' decisions into the run's metrics.
Without that record a short run is indistinguishable from a crashed one, and the
thresholds could only ever be re-argued rather than re-measured.

## 5. Workflow

The Rhei template should decompose the workflow into these phases:

1. **Convert issue** — fetch one `code-coverage-improvement` issue, parse the
   coordinate, create or reuse the worktree, and record conversion rationale.
2. **Prepare library** — create or verify the code coverage suite, prepare
   source context, and record baseline facts for the launcher-validated
   coordinate.
3. **Generate API inventory** — a deterministic program state, not an agent
   turn: it enumerates the public user-callable surface of the resolved
   library jars and writes compact JSON and Markdown reports. The inventory's
   scope is the artifact's committed `allowed-packages`, taken whole
   (§root/FS-metadata): a class is in scope when it lies under any of those
   packages, the same any-of rule the metadata validator enforces. A library
   that declares several packages — 270 of the repository's artifacts do —
   is inventoried across all of them; restricting to one silently shrinks
   the API phase's whole target universe. The program's exit code is the
   transition, exactly as in native-metadata preparation.
4. **API coverage loop** — one task cycling deterministic measurement and an
   agent cover pass. Measurement runs JVM JaCoCo
   plus exact API-inventory correlation, persists `api-cover-report-<n>` history
   and one fixed-location report, and decides the loop: the phase completes when
   no uncovered public target remains, when the pass yield collapses (§AR-code-coverage-improvement.4.3), or
   when the fixed budget of `coverage_iterations` (default 15) passes is spent.
   When the loop continues, measurement also derives the prompt of at most 200
   exact JaCoCo-uncovered public methods from that report. The cover agent attempts the complete supplied batch through
   normal public API behavior and always returns to measurement. Reachability
   metadata and Native Image are intentionally out of scope in this phase.
5. **Prepare native metadata** — run once after the API loop and before
   deep discovery, as a deterministic program state, not an agent turn: the
   phase runs the shared native test verification gate
   (§FS-native-test-verification-gate) with the coverage suite included in
   every Gradle command, so JVM-agent metadata, the native trace loop, and the
   gate's single terminal analysis-agent repair carry
   `-PincludeCodeCoverageSuite=true` end to end. The gate's diagnose-first
   repair prompt may fix a metadata condition or rewrite a native-incompatible
   generated coverage test to a native-compatible public-API path; rewriting
   preserves the test's JVM JaCoCo coverage, which is why it is preferred over
   removal. The program's exit code is the transition: success completes the
   phase, and an unrepaired gate failure routes to human intervention — the
   outcome is never narrated in an artifact for a later phase to trip over.
6. **Deep coverage loop** — the same measure/cover cycle for the deep target
   universe (§AR-code-coverage-improvement.4.2). Measurement runs JaCoCo over
   the library-owned method set, builds and runs native tests with PGO
   instrumentation and sampling, loads one coherent analysis call-tree CSV
   triplet, routes exact JaCoCo-uncovered targets one uncovered call past
   executed code (§AR-code-coverage-deep-navigation.2), retains
   every record in JSON plus sampled-guidance LCOV, persists
   `discovery-report-<n>` history and one fixed-location report, and decides
   the loop with the same fixed `coverage_iterations` budget and the same
   marginal-yield stop (§AR-code-coverage-improvement.4.3), and derives the compact
   at-most-200-method prompt when it continues. The cover agent batches related paths, reaches
   internal methods through public behavior, and always returns to measurement;
   it writes no target state — measurement tracks attempts and rotation
   deterministically from its own report history.
7. **Finalization and stats** — a deterministic step program: read the
   machine-readable conversion record; run `splitTestOnlyMetadata` and then
   `checkMetadataFiles`; apply and check formatting with `spotlessApply` and
   `spotlessCheck`; run checkstyle over the coordinate's subprojects
   (including the tracked coverage suite); run the regular JVM tests (`javaTest`)
   and the tracked extension suite (`codeCoverageTest`); regenerate the
   coordinate's committed library stats from the combined main-JAR-only JaCoCo
   report; and persist final metrics from the baseline and final JaCoCo and deep reports. After a finalization
   repair, the final reports come from one agent-free deterministic
   remeasurement, including each phase's recorded stop decision
   (§AR-code-coverage-improvement.4.3). The stats update makes the repository coverage
   dashboard reflect the tests this workflow adds without counting classified
   artifacts such as an upstream test JAR in the denominator
   (§root/AR-test-harness.8). It is also the one step here that builds a native
   image: `generateLibraryStats` measures dynamic access from a native build, so
   the stats step, not the JVM suites, sets this phase's wall clock. A native
   build that fails fails the step (§root/AR-test-harness.8), so it never
   replaces the committed `dynamicAccess` figure. The metadata split is the
   same step the dynamic-access workflows run at their own finalization
   (§AR-forge-driver-queues.2), and for the same reason: metadata the
   extension suite needed only for its own helper types must not reach a
   consumer, and deciding that by hand is exactly what the task automates
   (§root/FS-metadata.2.1, §root/AR-test-harness.5). The step also fails the
   run when a legacy split-config file survives anywhere under the coordinate's
   test tree, which is how a tracing-agent artifact left behind by metadata
   preparation is caught before publication rather than in review (§AR-code-coverage-improvement.2).
   Gitignored files are exempt: the Gradle native plugin generates split-config
   files under `build/` as part of its own pipeline, and an ignored file can
   never be committed, so it is not a policy violation. Nothing
   at this stage validates the coverage tests under Native Image — the native
   build the stats step runs measures dynamic access and does not gate the run;
   a nonzero exit code names the failed step.
8. **Publication** — push the verified branch and let trusted GitHub Actions
   open the pull request. In both modes this is a deterministic program state:
   the helper validates its own inputs, and its exit code is the transition —
   success completes the task, failure parks it in `human-intervention`.
   Local publication stages the coverage suite, the
   metadata it justified, and the stats finalization regenerated, rebases onto
   upstream `master`, runs the
   pre-publication verification gate, writes
   `stats/<group>/<artifact>/<version>/forge-publication.json`, and pushes
   `ai/<login>/...` — nothing else. `Forge Branch Ready` then validates that
   exact commit as data, and only its success lets `Forge Open PR` render the
   body and open the PR as the machine account, with the fixed `GenAI` and
   `code-coverage-improvement` labels and the configured reviewers
   (§AR-actions-publication). The workflow keeps no PR-creation credential and
   opens nothing itself (§AR-forge-verification-publication-boundary).

   The descriptor carries the render inputs and only those: coordinate, coverage
   suite path, the whole-run coverage checkpoints and phase gains, the
   human-intervention flag, the generating model and thinking
   level, and per-phase token usage read from the Rhei accounting directory. The body links
   its issue with `Fixes:`, never conditionally: one run publishes one pull
   request, so merging it closes
   the issue that claimed the coordinate (§AR-issue-linking). Per-target
   rosters, sampled PGO evidence, and the validation command list stay in the
   finalization artifacts: the target counts restate what the coverage figures
   already say, and the commands embed the run's own absolute worktree paths,
   which no reader of the PR can execute. A reviewer who wants per-target detail
   reads it from the run.

   The trusted renderer presents the run as sequential checkpoints under the
   coverage accounting rule below (§AR-code-coverage-improvement.5.1), never as two phases on their own
   scales: it divides every figure by the one frozen universe finalization
   recorded, so a phase's gain is the distance from the checkpoint the previous
   phase ended on. It computes no denominator of its own — the counting happens
   once, where the JaCoCo reports are, and the renderer reads the result. A
   phase whose accounting is not yet written is omitted from the token table
   rather than reported as zero; publication itself is normally omitted, since
   its own invocations are still running when the descriptor is written.

   The head branch is
   `ai/<login>/code-coverage-<artifact>-<version>-<model>[-<suffix>]-<publication-id>`.
   The model segment is the model of the run's `worker_agent` target — the
   trailing component of `<agent>[<mode>]:<provider>/<model>` — so a coordinate
   measured on two models publishes two branches without any operator action,
   and the branch names what generated the pull request it carries. The
   publication ID is derived from the issue, the finalized run's `generatedAt`
   timestamp, the coordinate, and the task type, so it separates two runs that
   share a model while a retried publication of one run rebuilds the same branch
   and reuses its pull request. `branch_suffix` no longer keeps runs apart; it
   only labels which run a branch belongs to.


### 5.1 Coverage accounting

Every count and every ratio the workflow publishes obeys three rules. They exist
because violating them silently understates a run: an earlier revision reported
each phase against its own roster and took the two phases' snapshots at
different points in the run, which both inflated the baseline and discarded the
public API methods the deep phase covered after the API phase's last report.

1. **One universe, frozen once.** The denominator is the complete set of library
   method **ids** JaCoCo can rule on: the API inventory's reportable entries plus
   the deep roster, which are disjoint by construction because the deep roster is
   exactly the library methods the inventory does not hold. It is resolved once,
   from the run's own rosters, and never recomputed per phase. Inventory entries
   JaCoCo does not report are excluded — no run can cover them, so charging them
   to a denominator understates every figure that divides by it.
2. **One report per checkpoint, one routine.** A checkpoint counts both universes
   from a single JaCoCo report by looking up the frozen ids. Summary fields that
   separate phases computed for themselves are never added together: they belong
   to different instants of the run, and combining them presents two different
   instants as one figure. The API/deep boundary is therefore read from the deep
   phase's own first report, not from the API phase's last one.
3. **A missing id is an error, not a zero.** If a frozen id is absent from a later
   report the universe moved, and finalization fails rather than quietly
   reporting against a smaller denominator.

Each phase's gain is then the distance between consecutive checkpoints, the
phase gains sum to the run's gain, and no separate combined figure is needed.
These are the only coverage figures finalization records, as in the benchmark
(§FS-code-coverage-benchmarking.4): absolute coverage at each checkpoint and
each phase's gain on the one denominator. No phase keeps a ratio on a roster of
its own. Once the deep phase also targets the public methods the API phase left
uncovered (§AR-code-coverage-improvement.4.2), such a ratio loses them: the API
roster's last report precedes their coverage, and the internal roster never
holds them.

The pipeline tasks run unreviewed: deterministic helpers, schema-validated
artifacts, and zero-exit validation gates decide their completion. The
finalization task executes as a deterministic program of numbered steps whose
nonzero exit code names the failed step, and its completion is decided by a
deterministic verification program, not by an agent's own claim: it checks the
finalization artifacts exist, schema-validates the final metrics, and inspects
their outcomes. Fixable step or verification failures return to a bounded fix
state, after which one agent-free final remeasurement refreshes JaCoCo,
sampled PGO, call-tree, and discovery evidence before the steps re-run. A failed
final remeasurement routes directly to human intervention; failed targets or an explicit
human-intervention flag in the metrics, and failures that survive the fix
budget, route to human intervention. A program whose exit code routes the
task into a final state also owns the ticket's terminal result: Rhei writes
none on its behalf and holds the task in its state until the file exists, so
every such program writes a one-line summary to `RHEI_RESULT_PATH` before it
exits zero. The runner-backed benchmark states do this through the runner;
the inline programs do it themselves.

Every fix state that can be entered more than once is a counted Rhei state and
writes a visit-scoped output. API and deep fix states use the corresponding
measurement visit cap, which records each fix entry without tightening the
measurement-owned retry budget. Finalization has two separate `fix_passes`
repair budgets: one for failures from the numbered step program and one for
failures from artifact verification. The execution and verification states each
allow `fix_passes + 1` visits because their first visit is the initial attempt,
not a repair. Both paths share the finalization fix state, whose
`fix_passes * 2 + 2` visit cap is only large enough not to tighten either
path-owned budget. Its counted visits ensure that an output from an earlier
repair pass cannot satisfy the output-existence completion check for a later
pass.

### 5.2 Execution sequence

The run is shown as a sequence because every phase boundary is a state
transition the orchestrator decides from one process exit code, and the loops
deliberately hand control back and forth between deterministic measurement and
an agent pass. The same sequence executes in issue mode and in benchmark mode
(§FS-code-coverage-benchmarking.2); only the first and last calls differ.
Each shaded rectangle is one task of the instantiated plan, so a failure
report naming a task points at exactly one box.

```mermaid
%%{init: {"themeVariables": {"noteBkgColor": "#eef2f7", "noteTextColor": "#0f172a", "noteBorderColor": "#94a3b8", "signalTextColor": "#0f172a", "signalColor": "#334155", "actorTextColor": "#0f172a", "actorBkg": "#e2e8f0", "actorBorder": "#64748b", "labelTextColor": "#0f172a", "labelBoxBkgColor": "#e2e8f0", "labelBoxBorderColor": "#64748b", "loopTextColor": "#0f172a", "sequenceNumberColor": "#ffffff"}}}%%
sequenceDiagram
    autonumber
    participant R as Rhei orchestrator
    participant P as deterministic state programs
    participant A as worker agent
    participant X as analysis agent
    participant W as source worktree

    rect rgb(147, 197, 253)
        note over R,P: Task code-coverage-convert
        R->>P: convert fixed inputs (issue or benchmark cell)
        alt inputs are coherent
            P-->>R: conversion record written, exit 0
        else inputs rejected
            P-->>R: exit 1, park in human-intervention
        end
    end

    rect rgb(134, 239, 172)
        note over R,W: Task code-coverage-prepare
        R->>A: execute with the helper the task names
        A->>W: create or verify the coverage suite, stage baseline facts and source context
        A-->>R: artifacts written, completed
    end

    rect rgb(253, 224, 71)
        note over R,W: Task code-coverage-api-inventory
        R->>P: api-inventory runs the inventory helper
        P->>W: javap over every class under the artifact's allowed-packages
        alt inventory written
            P-->>R: exit 0, completed
        else a jar or javap failed
            P-->>R: nonzero exit, park in human-intervention
        end
    end
    note over R,A: execute edges carry no exit-code discriminator, so completed is always the edge taken

    rect rgb(253, 186, 116)
        note over R,W: Task code-coverage-api-coverage
        loop measure then cover, budget coverage_iterations
            R->>P: api-measure opens or resumes the iteration marker
            P->>W: compileTestJava, codeCoverageTest, jacocoCodeCoverageReport
            P->>P: join JaCoCo with the API inventory, write api-cover-report-n
            opt no cached graph yet
                P->>W: extract the static call graph from the library jars
            end
            alt no uncovered target, marginal yield (§4.3), or budget spent
                P-->>R: exit 0, phase completed
            else uncovered targets remain and budget is left
                P->>P: rank targets by unlocked code, render the cover prompt
                P-->>R: exit 10, schedule api-cover
                R->>A: api-cover with the rendered prompt in its message
                A->>W: write behavior tests in the coverage suite
                A-->>R: turn ends, back to api-measure
            else a measurement step failed
                P-->>R: exit 1-5 names the step, schedule api-fix
                R->>A: api-fix repairs the suite
                A-->>R: back to api-measure on the same iteration
            end
        end
    end

    rect rgb(249, 168, 212)
        note over R,W: Task code-coverage-prepare-native-metadata
        R->>P: native-metadata runs the shared native trace gate
        P->>W: generateMetadata staged, with the coverage suite traced
        P->>W: test against the staged metadata
        loop while the binary exits 172 with new trace metadata
            P->>W: runNativeTraceImage, accept the traced entries
        end
        opt the gate cannot converge deterministically
            P->>X: one terminal diagnose-first repair (§FS-native-test-verification-gate)
            X->>W: fix a metadata condition, or rewrite a native-incompatible test
        end
        alt durable metadata passes the re-run
            P-->>R: exit 0, phase completed
        else gate failed
            P-->>R: exit 3, park in human-intervention
        end
    end

    rect rgb(196, 181, 253)
        note over R,W: Task code-coverage-deep-coverage
        loop measure then cover, budget coverage_iterations
            R->>P: deep-measure opens or resumes the iteration marker
            P->>W: jacocoCodeCoverageReport
            P->>W: nativeTestPGOSampling, then runNativeTestPGO on the .iprof
            P->>P: map samples and counters onto the static graph, write discovery-report-n
            alt no actionable target, marginal yield (§4.3), or budget spent
                P-->>R: exit 0, phase completed
            else actionable targets remain
                P-->>R: exit 10, write the group-session queue, schedule deep-dispatch
                R->>A: deep-cover once per queued session, each handed out by deep-dispatch
                A->>W: reach internal methods through public behavior
                P-->>R: queue empty, deep-dispatch exits 0, back to deep-measure
            else a measurement or native build step failed
                P-->>R: exit 1-7 names the step, schedule deep-fix
                R->>A: deep-fix repairs metadata or the suite
                A-->>R: back to deep-measure on the same iteration
            end
        end
    end

    rect rgb(94, 234, 212)
        note over R,W: Task code-coverage-finalization
        R->>P: reviewed-execute runs the finalization program
        P->>W: splitTestOnlyMetadata, checkMetadataFiles, config policy
        P->>W: checkstyle, javaTest, codeCoverageTest
        P->>W: generateLibraryStats builds the dynamic-access native image
        P->>P: write final-metrics.json and final-summary.md
        alt every step passed
            P-->>R: exit 0, schedule finalize-verify
        else step n failed
            P-->>R: exit n, schedule finalize-fix
            R->>A: finalize-fix repairs the named step
            A-->>R: hand to finalize-remeasure
            R->>P: agent-free remeasurement, then reviewed-execute again
        end
        R->>P: finalize-verify schema-validates the final metrics
        alt metrics valid and no intervention flag
            P-->>R: exit 0, completed
        else repairable gap
            P-->>R: exit 75, schedule finalize-fix or park when its budget is spent
        else failed targets or intervention flag
            P-->>R: exit 80, park in human-intervention
        end
    end

    rect rgb(203, 213, 225)
        note over R,W: Task code-coverage-publication (issue) or code-coverage-benchmark-publication (benchmark)
        alt issue mode
            R->>P: publication runs the publish helper
            P->>W: rebase onto master, write the descriptor, push the ai/ branch
            P-->>R: exit 0 completed, nonzero human-intervention
            note over P,W: trusted Actions validate the pushed commit and open the PR (§AR-actions-publication)
        else benchmark mode
            R->>P: benchmark publish collects run evidence
            P->>W: append the compact result, push the result-only branch
            P-->>R: exit 0 completed, exit 1 human-intervention
        end
    end
```

The numbered calls collapse into seven stages. Each stage either reaches a
terminal state or hands the task to exactly one next state chosen by the exit
code of the process that just finished:

| Stage | Owner | What it establishes | Exit |
| --- | --- | --- | --- |
| Conversion | deterministic program | The fixed inputs are coherent and the worktree, coordinate, and run record exist before any agent runs | `completed`, or `human-intervention` on exit 1 |
| Phase execution | worker agent | Prepare runs one agent turn around the staging helpers | The first legal `execute` edge, `completed` |
| API inventory | deterministic program | The full public surface under every committed allowed package, as exact target ids | Exit 0 completes; nonzero parks in `human-intervention` |
| Native metadata | deterministic program and gate analysis agent | Durable metadata that survives the gate's finalized re-run, with the coverage suite included end to end | Exit 0 completes; exit 3 parks in `human-intervention` |
| API loop | measurement program and worker agent | Exact JaCoCo-vs-inventory truth, a ranked prompt, and a recorded stop decision every pass | Exit 0 completes the phase; 10 schedules a cover pass; 1-5 schedule a repair |
| Deep loop | measurement program and worker agent | The same cycle over the deep target universe with sampled-PGO navigation | Exit 0 completes; 10 queues sessions for `deep-dispatch`; 1-7 repair |
| Finalization | deterministic programs and fix agent | Split metadata, style, JVM suites, regenerated stats, and schema-valid final metrics | Exit 0 verifies then completes; a failed step number routes to repair and remeasurement; 75/80 gate verification |
| Intervention parking | orchestrator | A gating state that stops the run where a person can resume it toward any phase entry, completion, or cancellation | Manual transition only |
| Publication | deterministic program (both modes) | A pushed branch whose descriptor lets trusted Actions open the pull request, or a pushed benchmark result | Exit 0 completes; nonzero parks in `human-intervention` |

**Edge selection is first-match by exit code.** A program state maps each exit
code it can produce to one destination, so the exit code is the whole decision:
0 means the phase is done (for `deep-dispatch`, the pass), 10 is the
loop-continue signal, and a small positive code names the failed step for the
repair prompt. When two edges share an exit code — every measure state maps its
failure codes to both its fix state and `human-intervention` — the orchestrator
takes the first whose destination still has visit budget, so the fix state
absorbs failures until its `visits` cap is spent and the same exit code then
parks the task. Agent (`execute`, cover, fix) edges carry no exit-code
discriminator at all; their first edge is taken whenever the turn ends without a
process failure, which is why an agent can only report a blocker in its
artifacts, not choose its own transition.

**Measurement owns the loops.** Only `api-measure` and `deep-measure` move a
loop forward: they write the numbered report history, compute the stop decision
(§AR-code-coverage-improvement.4.3), and render the next prompt, which reaches the cover agent as a handoff
(§AR-code-coverage-prompts.3). A deep pass hands it out as group sessions
(§AR-code-coverage-deep-navigation.4) and stays one measurement. The cover agent writes tests and returns; it records no coverage
claim and no target state. A repair pass re-enters measurement on the same
iteration through the active-measurement marker, so a failed measurement plus
its fix can never masquerade as a zero-yield cover pass or spend loop budget.

**The native-metadata phase is a program around the shared gate.** The phase
helper calls the native test verification gate
(§FS-native-test-verification-gate) with the coverage suite merged into every
command: JVM-agent metadata first, the exit-172 trace loop second, and one
terminal diagnose-first analysis-agent repair last. The helper's exit code is
the state transition, so a gate failure parks the task in `human-intervention`
instead of surviving only as prose in an artifact. The gate's repair may
rewrite a native-incompatible generated coverage test to a public-API path —
the one repair class a metadata-only fix loop can never reach.

**Human intervention is a parking state, not an error.** Nothing executes
there. A person resumes the task over one of the recovery edges — back into
`execute`, either measure state, or `reviewed-execute` — or ends it with
`completed` or `cancelled`. In benchmark mode a parked or unpublished run is
additionally preserved on disk and reported for retry
(§FS-code-coverage-benchmarking.3).

**Publication differs by mode, not by shape.** Both modes are deterministic
programs. Issue mode runs the publish helper, which validates the finalized
metrics against the coordinate, rebases, writes the coordinate's publication
descriptor, and pushes the `ai/` branch; trusted Actions own everything after
the push (§AR-actions-publication). Benchmark mode runs a program that appends the
compact result to the per-coordinate results file and pushes that
result-only branch without touching GitHub itself; the trusted publisher
validates it from the branch diff (§FS-code-coverage-benchmarking.3).

## 6. Acceptance Criteria

A code coverage improvement run is successful only when all of these hold:

- A Rhei template can convert one `code-coverage-improvement` issue into an
  executable workspace with deterministic finalization verification and bounded
  fix routing.
- Re-entering an API, deep, or finalization fix state starts a fresh agent pass
  and requires a distinct visit-scoped fix artifact.
- The generated tests are meaningful behavior tests and do not invoke internal
  methods directly merely to raise coverage.
- Public API and deep implementation work use separate reports and prompts.
- API inventory generation produces compact JSON and Markdown for public
  user-callable methods and constructors.
- API iteration zero establishes a JaCoCo baseline; each public API agent
  iteration is followed by exact JaCoCo correlation.
- API prompts contain only exact JaCoCo-uncovered public targets and ask the
  agent to attempt the complete supplied batch.
- Deep targets are library-owned JaCoCo methods outside the API inventory,
  plus the inventory entries JaCoCo reports uncovered when the API phase ends.
  Exact JaCoCo evidence alone determines their status.
- PGO samples and counters, the control-flow table, and the static call graph
  change only deep-path guidance and ranking; they never change covered,
  uncovered, or unknown status.
- A prompted route's only uncovered method is its target, called from a method
  JaCoCo reports covered (§AR-code-coverage-deep-navigation.2). Distance is the
  shortest such route from a recorded stack, or from a sampled frame when the
  profile records none; every other ranking preference
  only breaks equal-distance ties (§AR-code-coverage-deep-navigation.2.2).
- Full JSON retains every deep target and path record. Prompt Markdown contains
  at most 200 actionable methods and uses compact `Observed` /
  `Uncovered paths` navigation.
- The last budgeted deep-cover iteration is followed by a final report before
  finalization.
- Sampled observations emitted as LCOV contain positive sample evidence only
  and are labeled guidance-only.
- Completion and skip state, with attempt-ordered rotation, prevent a hard
  target batch from starving later methods.
- Existing dynamic-access coverage, metadata validity, JVM/native tests, and
  local CI-equivalent verification do not regress.
- Metrics and PR evidence keep JaCoCo coverage results separate from PGO
  guidance and include the validation commands.

The checked-in Rhei example must pass:

```bash
rhei validate examples/code-coverage-improvement-example
rhei run examples/code-coverage-improvement-example --dry-run --parallel 2
```

## 7. Boundaries

PGO profile data is navigation, not a replacement for JaCoCo or maintainer
review. The workflow must not claim that profile growth or sample absence proves
coverage or semantic completeness. Metrics and the PR description expose
JaCoCo results, sampled paths, generated-test rationale, and target outcomes
as separate evidence so reviewers can judge whether the tests exercise
valuable library behavior.

The workflow has a runnable Rhei lane backed by deterministic Forge helpers for
API inventory, exact JVM JaCoCo validation, native metadata preparation,
PGO/static-path correlation, durable target state, final metrics, and
PR publication. The `nativeTestPGOSampling` / `runNativeTestPGO` Gradle tasks
provide the instrumented and sampled profile and coherent call-tree inputs. A Forge driver or
driver mode is still required before the control plane can autonomously claim
issues and launch this lane; that missing integration does not make the Rhei
workspace or helper chain non-executable
(§AR-code-coverage-improvement.3).


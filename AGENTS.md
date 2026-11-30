# Development Cheat Sheet

## Prerequisites (assume exists)
- JAVA_HOME set to JDK 25 (GraalVM recommended to match CI)
- Docker
- grype v0.104.0 (install: curl -sSfL https://get.anchore.io/grype/v0.104.0/install.sh | sudo sh -s -- -b /usr/local/bin)

## Setup
- Always use Gradle wrapper from repo root:
  - Unix: ./gradlew <task> [options]
  - Windows: gradlew.bat <task> [options]
- Tip: add --stacktrace for debugging

## One command for complete infrastructure testing
./gradlew testAllInfra -Pparallelism=4 --stacktrace

## Code Style
- Always try to reuse existing code.
- Be assertive in code.
- Write type annotations in all functions and most variables.
- Document code without being too verbose.
- In Java and Groovy, always import classes and use them without qualified names.
- In Java use multi-line strings where possible.
- In Java use the markdown style for comments.

## Testing individual components

- Clean previous build outputs for the selected coordinates: ./gradlew clean -Pcoordinates=[group:artifact:version|k/n|all]
- Pre-fetch Docker images allowed by metadata (used in tests) for the selected coordinates: ./gradlew pullAllowedDockerImages -Pcoordinates=[group:artifact:version|k/n|all]
- Validate reachability metadata files for the selected coordinates: ./gradlew checkMetadataFiles -Pcoordinates=[group:artifact:version|k/n|all]
- Run Checkstyle for the selected coordinates: ./gradlew checkstyle -Pcoordinates=[group:artifact:version|k/n|all]
- Compile test sources for the selected coordinates: ./gradlew compileTestJava -Pcoordinates=[group:artifact:version|k/n|all]
- Run JVM-based tests for the selected coordinates: ./gradlew javaTest -Pcoordinates=[group:artifact:version|k/n|all]
- Build native images used by native tests (compile-only) for the selected coordinates: ./gradlew nativeTestCompile -Pcoordinates=[group:artifact:version|k/n|all]
- Run all tests for the selected coordinates: ./gradlew test -Pcoordinates=[group:artifact:version|k/n|all]


## Check style and formatting
- Style check: ./gradlew checkstyle
- Format check: ./gradlew spotlessCheck

## Testing the metadata
- Single library (replace with group:artifact:version):
  - ./gradlew pullAllowedDockerImages -Pcoordinates=group:artifact:version
  - ./gradlew checkMetadataFiles -Pcoordinates=group:artifact:version
  - ./gradlew test -Pcoordinates=group:artifact:version
- Sharded example (1/64):
  - ./gradlew pullAllowedDockerImages -Pcoordinates=1/64
  - ./gradlew checkMetadataFiles -Pcoordinates=1/64
  - ./gradlew test -Pcoordinates=1/64

### Generating Metadata
- Generate metadata for a certain library version:
   - ./gradlew generateMetadata -Pcoordinates=com.hazelcast:hazelcast:5.2.1
- Generate metadata for a certain library version and derive `user-code-filter.json` from the resolved library JAR:
   - ./gradlew generateMetadata -Pcoordinates=org.postgresql:postgresql:42.7.3 --agentAllowedPackages=fromJar
- Generate metadata for a certain library version and create or update the user-code-filter.json:
   - ./gradlew generateMetadata -Pcoordinates=org.postgresql:postgresql:42.7.3 --agentAllowedPackages=org.example.app,com.acme.service

### Fix failing tasks

- Generates new metadata for library's new version which is failing native-image run:
  - ./gradlew fixTestNativeImageRun -PtestLibraryCoordinates=org.postgresql:postgresql:42.7.3 -PnewLibraryVersion=42.7.4

## Docker Image Vulnerability Scanning
- Changed images between commits:
  - ./gradlew checkAllowedDockerImages --baseCommit=$(git rev-parse origin/master) --newCommit=$(git rev-parse HEAD)
- All allowed images:
  - ./gradlew checkAllowedDockerImages

## Compatibility Automation (latest library versions)
- List libs with newer upstream versions:
  - ./gradlew fetchExistingLibrariesWithNewerVersions --quiet
- Record a newly tested version:
  - ./gradlew addTestedVersion -Pcoordinates="group:artifact:newVersion" --lastSupportedVersion="oldVersion"
  - Example: ./gradlew addTestedVersion -Pcoordinates="org.postgresql:postgresql:42.7.4" --lastSupportedVersion="42.7.3"

## Releases and Packaging
- Package artifacts: ./gradlew package

- **Never cite under `tests/src`.** Checkstyle holds that suite to ASCII, so the
  `§` marker cannot appear in a test file.

## Publishing changes for a maintainer

Agents that work for a maintainer publish through the maintainer pull-request
workflow (`.github/workflows/maintainer-open-pr.yml`), the way the implement
queue does (§FS-maintainer-agent-queues.2). This covers supervising agents
and every subagent they launch.

- Push each change straight to `oracle/graalvm-reachability-metadata` on its
  own branch: the maintainer's prefix from the `MAINTAINER_PR_BRANCHES`
  repository variable plus a short kebab-case name without `/`. For example,
  `vj/auto-<short-name>` for `vjovanov` and `mm/auto-<short-name>` for `kimeta`.
  The branch must be at least one commit ahead of `master`.
- Never run `gh pr create`. The workflow opens the pull request against
  `master` as `graalvmbot` within a few minutes. The maintainer is then not
  its author and stays eligible to approve it. Poll
  `gh pr list --head <branch> --json number,url` until it appears.
- The pull request starts with the template title `Auto PR: <short-name>` and a
  placeholder body. Replace both with `gh pr edit <n> --title ... --body-file -`:
  - a title that names the change;
  - a body that states the problem first, then what changed and why, how it
    was verified, and any `Fixes #<issue>`.

  Keep the `## Commits` section and everything below it as the workflow wrote
  them. Do not add an AI attribution footer.
- Request a review from the maintainer you work for. Merge only after an
  approval and green required checks, never with `--admin`.

<!-- BEGIN GRUND MANAGED BLOCK -->
## Grounding with grund (block v39)

This project uses [`grund`](https://github.com/agent-grounds/grund): every spec, goal, decision, and end-to-end test has a stable ID `<KIND>-<slug>[.<section>]` (`KIND ∈ {GRUND, GOAL, PRCPL, FS, AR}`), cited with the marker `§` — e.g. `<§>FS-user-login.3.1`, where the ID is a shape illustration rather than a real one in this repo, which is what the `<§>` escape says. Type `$$` in a grund-aware editor and it becomes `§`. Bare ID-shaped tokens are ignored — `[reference] strict = true` is set in `grund.toml`, so only `§`-prefixed citations are checked.

### Grounding from a citation

A `§<ID>` is a pointer to a fact, not a file path. Resolve it with `grund` and climb only as far as needed:

- `grund <ID>` — the lead (heading-less, cut at the first child section). The cheap first read for a bare `§<ID>` citation.
- `grund <ID> --toc` — the lead plus the nested section map. Use to choose which subsection to fetch next.
- `grund <ID> --full` — the entire body. Escalate to this when narrower reads aren't enough.
- `grund <ID> --brief` — heading + first paragraph only.
- `grund refs <ID>` — every site that cites the ID; add `--summary` for one line per file. Run before renaming or moving a declaration.
  After the rename or move, edit the declaration and affected authored citation IDs, then run `grund fmt --write` from the config/project root or workspace root. When cross-reference emission applies, it re-derives generated Markdown link destinations and anchors; the root-scoped run also updates eligible section locks. Run `grund check` and `grund fmt --check`, then commit the lock changes. Locks are keyed by ID, so a file move alone does not rename one. fmt does not replace authored IDs, repair arbitrary URLs, or silently approve a protected section move; fix citations or leave a pointer for that move first. See [Maintaining declarations](https://github.com/agent-grounds/grund/blob/main/docs/user-facing/structure.md#maintaining-declarations).
- `grund list` / `grund list --kind FS,AR` — discover IDs if you get lost
- `grund list --unused` — the declarations nothing cites yet, in one call
- `grund list --size=words --top 10` — find heavy leads and move detail into citable child points before reading them in full
- `grund list --glob '<KIND>-*' --total` — count the coordinates a pattern selects; `grund show --batch --glob '<KIND>-*' --toc --format json` then reads each one's section map in the same scan, from `.result.sections[]` (`path`, `title`, `depth`). `*` matches within one component, `**` any number of whole components, and `{a,b}` either alternative. More recipes: [Querying grund](https://github.com/agent-grounds/grund/blob/main/docs/user-facing/querying.md).

### Project map

- [GRUND](docs/grund.md): Why: repository motivation
- [GOAL](docs/goals.md): Where: repository direction and outcomes
- [PRCPL](docs/principles.md): Cross-cutting principles for how the repository works
- [FS](docs/functional-spec): Repository functional behavior and contributor-facing requirements
- [AR](docs/architecture): Repository architecture and build infrastructure
- [skills/](skills): Agent review and automation skills
- [.github/workflows/](.github/workflows): CI and release workflows: the gate on GitHub
- [.github/actions/](.github/actions): Composite actions the workflows reuse
- [.ephor/](.ephor): Maintainer agent queues: the ephor state machine, scripts and instructions
- [metadata/](metadata): The shipped reachability metadata, verbatim
- [tests/](tests): Per-library test projects that justify the metadata
- [tests/tck-build-logic/](tests/tck-build-logic): The TCK harness build logic the test projects run on
- [stats/](stats): Generated library statistics
- [docs/assets/](docs/assets): README images, shipped verbatim

### Project namespaces

A namespace is a project boundary, not a docs folder. The current project is the local namespace: cite its IDs as `§<ID>`.

Create or use a separate namespace when work introduces an independently checked app, package, service, or subproject. Give that project its own `grund.toml`, add it to the workspace root's `[workspace] members`, run `grund init` there, and set a stable `project_name`.

Do not create a namespace for a regular module or component that still belongs to this project. Cite across namespaces as `§alias/<ID>` and run `grund check` from the workspace root.

### Workspace members

Cross-project citations use §alias/<ID>, one alias segment per workspace level.

- [`forge`](forge/): Automation subproject that turns labeled issues into reviewed metadata pull requests
- [`graal`](graalvm-tickets/): Public snapshots of the GraalVM tickets that the repository's workarounds cite
- [`real-use-tests`](real-use-tests/): Realistic library scenarios run on the JVM and Native Image against the shipped metadata

### Declarations and citations

Declarations are heading lines `# <ID>: …` in markdown. In a code doc-comment (Rustdoc, Javadoc, JSDoc, Python docstring, Go `//`, …) drop the `#` — write `/// <ID>: …` directly. Numbered headings inside a declaration are citable sections: use depth-matching headings (`## 1. …`, `### 1.1 …`, etc.) so `§<ID>.1` / `§<ID>.1.1` resolve; mismatched heading depth is a `grund check` error. In a declaration body, Markdown or doc-comment, a heading may instead write only the component it adds and take the rest from the heading one level up: `### .1. Scope` under `## 3. Third` declares `§<ID>.3.1`, the one coordinate it is cited and reported by. After citing such a heading, run `grund fmt --write` so the section lock records it, and commit the lock. Every non-declaration heading inside a Markdown declaration body must carry a numbered or enabled named section path; file titles, headings that close the body, fenced examples, non-ATX text, and source doc-comments stay exempt, while bold labels remain the non-citable alternative. One doc-comment may declare multiple IDs (e.g. an `AR-` and an `FS-` on the same class) — each gets its own body. An inline source declaration is reachable from the configured kind home via a one-line stub: `# <ID>: [<path>](<path>)`.

### Rules

- **Spec first.** For behavior or design changes, write or update the most-specific spec point before code.
- **Cite as you write.** Place `§<ID>` at the point a claim or behavior is made — on the doc-comment for a whole behavior, inline beside the clause it enforces.
- **Marker = live citation.** A `§`-prefixed token resolves and is checked wherever it appears — including inside Markdown backticks. To mention an ID without citing it, write `<§><ID>`, omit the marker, or use a fenced code block.
- **Inline citation style.** Inline notes: ≤ 1 line preferred, hard cap 3 lines; ≤ 100 columns. A note is one comment block: a blank line splits it, an empty comment line does not. Doc-comments (`///`, `//!`, `/** */`, a docstring, a Go, Ruby, shell, SQL or Lisp comment right above a definition) are documentation, not notes: they are never measured, so cite in-sentence there.
- **Always cite the most-specific point.**

### Citation directions

`must`/`never` are `grund check` errors; `should`/`avoid` are suggestions (`grund check --suggestions`).

- Each **GOAL** declaration must cite GRUND.
- Each **PRCPL** declaration must cite GOAL.
- Each **FS** declaration should cite GOAL or FS.
- Each **AR** declaration must cite FS or GOAL.
- Each file in **skills/** that cites anything must cite FS; should cite AR. A file there that cites nothing is not checked; `require_grounding = true` on its `[[kinds]]` row makes it a finding.
- Each file in **.github/workflows/** that cites anything should cite FS or AR. A file there that cites nothing is not checked; `require_grounding = true` on its `[[kinds]]` row makes it a finding.
- Each file in **.github/actions/** that cites anything should cite FS or AR. A file there that cites nothing is not checked; `require_grounding = true` on its `[[kinds]]` row makes it a finding.
- Each file in **.ephor/** that cites anything must cite FS; should cite AR. A file there that cites nothing is not checked; `require_grounding = true` on its `[[kinds]]` row makes it a finding.
- Each source file outside the Project map (**code**: Build files and repository scripts outside a kind home) that cites anything must cite FS; should cite AR.
Anything not listed above is allowed.

### Clickable citations

On repository web surfaces, link `§<ID>` to the PR branch in PR bodies, the reviewed commit in reviews, an exact commit for permalinks, and the default branch otherwise; fall back to plain when unsure.
<!-- END GRUND MANAGED BLOCK -->

## Grounding conventions for this repository

The block above is generated by `grund init` and is rewritten on every run, so
repository-specific conventions live here instead.

Start from [docs/README.md](docs/README.md) for the documentation index.

### Namespaces in this repository

`forge` is a workspace member with its own namespace and its own kinds
(`KIND ∈ {GRUND, GOAL, AR, FS, ROADMAP}`),
documented in [forge/AGENTS.md](forge/AGENTS.md). Inside `forge/`, cite Forge
facts as `§<ID>`; from repository docs, cite them as `§forge/<ID>` — for example
`§forge/GOAL-forge-direction`. Run `grund check` from the repository root, which
is the only place the workspace alias table is in scope.

`real-use-tests` is a second workspace member with its own namespace and kinds
(`KIND ∈ {GRUND, GOAL, FS, AR}`), documented in
[real-use-tests/AGENTS.md](real-use-tests/AGENTS.md). It holds the suite of
realistic library scenarios that run against the shipped metadata without
changing it. Cite its facts from repository docs as `§real-use-tests/<ID>` —
for example `§real-use-tests/FS-real-use-tests`.

`graal` is a third member, in [graalvm-tickets/](graalvm-tickets/AGENTS.md),
whose only kind is `GR`: public snapshots of the GraalVM tickets that
workarounds cite (§PRCPL-graalvm-workaround-tickets). A ticket is GraalVM's
fact, not this repository's, so it keeps its Jira ID in a namespace of its
own; grund would also refuse `GR` beside `GRUND`, since no citable kind may be
a prefix of another. Cite a ticket as `<§>graal/GR-<number>` from every
namespace; under `tests/src` and `real-use-tests/src`, where the marker cannot
appear, name the bare `GR-<number>`. Never write a snapshot by hand:
`grund fetch graal/GR-<number>` from the repository root writes it through
`graalvm-tickets/fetch-graalvm-ticket.py`, which needs Oracle's `gdev-cli` with
access to the GraalVM Jira. CI never fetches: `grund check` fails a `GR`
citation that has no committed snapshot, and the gate fails a bare one in a
test-source comment likewise. Delete a snapshot in the change that removes the
last workaround citing it.

### Additional rules

- **The spec is the foundation.** Every idea, issue resolution, and design change is
  checked against the spec before it is implemented. If it aligns, cite the most-specific
  point it implements and proceed. If it does not align, stop and say so, then offer the
  user two paths: **(dangerous)** change the spec, or work out how the idea fits inside
  the current constraints. Never widen a spec point silently to make an implementation
  legal. A spec change is dangerous because other points and code cite it: run
  `grund refs <ID>` first to see the blast radius, get explicit approval, and land the
  spec change as its own commit ahead of the code.
- **The spec says how and why, not what each file is.** Spec points state the behavior
  the repository guarantees and the reasoning behind it. They are not per-module or
  per-function descriptions — if a paragraph would go stale merely because a file was
  renamed or a function moved, it does not belong in the spec.
- **Grund and goals are namespace-local top-level docs.** Repository motivation
  and direction live in `docs/grund.md` and `docs/goals.md`; Forge motivation and
  direction live in `forge/docs/grund.md` and `forge/docs/goals.md`.
- **Document by component when complexity warrants it.** A complex component,
  such as a module, service, workflow family, script family, or large
  behavior-owning file, may have its own functional spec and architecture
  following the same behavior/requirements vs how split.
- **Do not over-nest simple components.** If a component only needs one
  architecture explanation and has no separate behavioral contract, keep it as a
  single architecture declaration/file rather than creating a subdirectory.
- **Every kind has its own home.** No two kinds may share a `file` or `folder`
  in `grund.toml`. A kind with one home file is declared as `file`, a kind that
  spreads across several files as `folder`. The generated project map links each
  kind to its home, so a shared home makes the map useless — the prefix must
  tell you which file or folder to open.
- **A folder home covers every file in it.** `docs/architecture/` is the `AR`
  folder home and `docs/functional-spec/` is the `FS` folder home, in both
  namespaces; every declaration in those folders carries that prefix, whichever
  file it sits in. A document is filed under the folder whose question it
  answers — the harness and CI document how the repository is wired, the two
  suites state what the shipped metadata and its tests must be — and the file,
  not the prefix, tells you which component it belongs to. Find a declaration
  with `grund list` or the folder's `README.md` index, not by its prefix.

## Work blocked on GraalVM

An issue or pull request stuck on a GraalVM or Native Image defect carries
`graalvm-bug` and links the `oracle/graal` issue and the `GR-<n>` ticket
(§FS-graalvm-blocked-work.1).

A failed build can report more than one error: the primary one, and others
printed beneath it as `Suppressed:`. Judge each by what it says, not by where it
appears, and check each one that points at GraalVM against `oracle/graal`. For
example, the dynamic-access build of `com.hazelcast:hazelcast:5.5.0` fails with:

```
The build process encountered an unexpected error:
java.lang.NoClassDefFoundError: jakarta/jms/Connection
    at java.base/java.lang.Class.getDeclaredFields0(Native Method)
    ...
    at java.base/java.io.ObjectStreamClass.lookup(ObjectStreamClass.java:227)
    at ...SerializationBuilder.registerIncludingAssociatedClasses(SerializationFeature.java:277)
    at ...PreserveOptionsSupport.lambda$registerPreservedClasses$2(PreserveOptionsSupport.java:250)
    ...
    Suppressed: com.oracle.svm.shared.util.VMError$HostedError: Reflection metadata cannot be queried before analysis is complete.
        ...
        at ...ProgressReporter.printAnalysisStatistics(ProgressReporter.java:523)
```

Both errors are GraalVM defects:

- The suppressed `HostedError` is already filed as oracle/graal#14823. When an
  analysis fails for any reason, the builder's cleanup prints statistics that
  can only be read after a finished analysis, so this error comes with every
  failed build. It does not cause the failure and blocks nothing; there is
  nothing more to file.
- The primary `NoClassDefFoundError` is the failure itself, and it was not yet
  filed. With `-H:Preserve=path=`, the builder registers the jar's serializable
  lambdas for serialization together with the classes they capture.
  `WriteJmsP$Supplier` creates such a lambda that captures itself, and it
  declares a field of type `jakarta.jms.Connection`, from an optional
  dependency that is not on the classpath. The builder fails the whole build
  instead of skipping that class, although it tolerates missing optional
  classes elsewhere.

When a Forge run you run or monitor labels an issue `human-intervention` and its
comment shows a GraalVM signal, take it to a ticket yourself:

1. Read the failing state's full log under
   `forge/runs/forge-<issue>-<attempt>/runtime/logs/`: the comment quotes only a
   bounded excerpt, which can cut off the `Suppressed:` errors. Check every
   error, the primary one and each `Suppressed:` one, against the signals of
   §FS-graalvm-blocked-work.1; stop if none shows one.
2. Search `oracle/graal` issues for each error that does. If the error that
   fails the build is already reported, comment on that issue with this case,
   unless it already names this library: the library, the error, and the
   GraalVM version the run failed on. An error that only comes with the
   failure, like oracle/graal#14823's, needs nothing.
3. For an error no issue reports, reproduce the failure on the latest GraalVM GA
   and EA the host gate uses. If it fails on either, file an `oracle/graal`
   issue with the error, the versions it fails and passes on, and the steps
   that reproduce it. If it passes on both, file nothing and say so on the
   Forge issue.
4. When the error that fails the build is a GraalVM defect, label the Forge
   issue `graalvm-bug` and declare it in one comment that opens with both
   tickets, as in `This is blocked on a GraalVM defect: oracle/graal#<n>
   (GR-<n>).`, then gives the error, the versions, and the steps that
   reproduce it. `GR-<n>` is the key of the Jira ticket the issue is mirrored
   to, numbered apart from GitHub (oracle/graal#14799 is GR-80923), and only
   Jira shows it: write `GR ticket pending` until a maintainer adds it.

An agent that cannot file the ticket labels the item `human-intervention` and
quotes the evidence instead. A workaround cites the ticket, so it can be
removed once the fix reaches CI's GraalVM (§FS-graalvm-blocked-work.3).

## Reviewing hand-authored maintainer PRs

A maintainer branch can carry hand-authored commits even though `graalvmbot`
opens the pull request (see Publishing changes for a maintainer, above) —
`vjovanov`'s queue mixes these with Forge-generated ones. A PR titled
`[GenAI] Add support for ...` or `[GenAI] Test fix for ...` is Forge's own
templated output and already covered by its automated review; skip it.
Everything else on that account is written by hand and needs a real review.

Review these with one subagent per PR, fanned out in parallel, each checking:

- **Soundness.** The stated problem is real, the diff matches the claim,
  every cited `§` point resolves and actually supports the claim, and tests
  are substantive rather than restating the change they are meant to prove.
- **Proportionality.** The change stays inside the bug's actual scope; it
  never narrows a general spec point to carve out one edge case.
- **A GraalVM defect must go through the hold, not around it.** A new
  `--initialize-at-build-time`-style flag must be justified by real library
  behavior. Citing a GraalVM ticket in its justification is only a legitimate
  release path when the underlying defect was actually labeled `graalvm-bug`
  and held (§FS-graalvm-blocked-work.3) — not used as an uncatalogued
  workaround for a defect nobody filed.
- **Root cause over symptom.** A PR that patches around a named,
  already-filed infra or Forge bug must say so explicitly; prefer the fix
  landing in the infra itself over repeating the workaround in each PR.

A review verdict is not a merge. Approve a sound PR with a real
`gh pr review --approve` — arming auto-merge alone leaves `reviewDecision:
REVIEW_REQUIRED` under branch protection and nothing lands. Comment on an
unsound PR naming the concern and suggesting the author close it; never close
another author's PR directly. Re-review a PR only once its content has
changed since the last pass.

<!-- BEGIN FISSILE MANAGED BLOCK -->
## Keeping Files Small With fissile (v3)

This repository caps file size with [`fissile`](https://github.com/vjovanov/fissile)
so that agents spend fewer tokens reading. Run `fissile check --staged` before
claiming work is done; its findings say what to split and how. Where the
pre-commit hook is installed it runs that same check — never get past it with
`--no-verify`.
<!-- END FISSILE MANAGED BLOCK -->

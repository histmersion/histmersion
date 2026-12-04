# M0 lane A: the build and the enforcement skeleton (status 2026-12-04)

## In place

- **The branch `next`** (D1): master's tree with the plan, without the old Scala build; the reused assets stay.
- **The build** (`project/enforcement/`, `build.sbt` is one line): sbt 2.1.0 with sbt-kubuszok 0.2.6, Scala 3.10.1.
  Every project (152) is generated from `Architecture.scala`: the kernel projects, every area's parts of
  `design/modules.md`, the JS rows of the wire parts, the clients, the plugins, the tool projects.
- **Load checks** (E-GRAPH, E-MIG): a project or an edge the table does not generate, a setting written in a `.sbt`
  file, an sbt plugin defined in the build outside `project/enforcement`, a `.sbt` or `.java` file under `modules/`,
  build code outside `project/enforcement`, a changed or misnamed migration (pins of V109–V116 from master).
- **Library checks at `update`** (E-LIB, E-ALTERNATIVE): every resolved module against its part kind's allow-list
  (inheriting what its generated dependencies bring), and the Kindlings alternatives of `design/dependencies.md` §4.
- **Flags** (`Flags.scala`): enforcement.md §4 without `-Wall` (finding 1); `-Yexplicit-nulls` everywhere but the
  compiler plugin; capture checking per `design/capabilities.md` §6 behind `CaptureChecking` (JS off until lane B's
  spike); the Kindlings derivation policy, `opt-in` with `optInByImport=false` in every namespace, scopes per part.
  Formatting is checked before every compile (`scalafmtCheck`, format-on-compile off).
- **`histmersion-rules`** (`modules/enforcement-rules`): 35 rules as errors (below), each with a unit test (refused and
  admitted code) and a canary.
- **Canaries** (`modules/enforcement-canaries`): one source per compile rule, compiled with the real flags of the part
  it names and the plugin; it must fail with its id only. One build canary per build rule
  (`scripts/enforcement/build-canaries.sh`, `-Dhistmersion.canary=<id>` can only add a violation). The set of canaries
  must equal the set of rule ids the plugin and the build declare.
- **CI** (`.github/workflows/next.yml`): format, build (`sbt "testOnly *"`), build canaries.
  **Integrity** (`integrity.yml`, `pull_request_target`): the base branch's enforcement paths
  (`.github/enforcement/paths`) replace the pull request's, then format, build and canaries run; commits touching
  them must carry the owner's enforcement signature (`scripts/enforcement/verify-signatures.sh`).
- **Agent hook** (`.claude/hooks/deny-enforcement-edits.sh`): refuses agent edits of enforcement paths,
  `--no-verify`, unsigned commits and force pushes of `next`/`master`. Prepared, not wired (owner step 3).

## Compile rules implemented

E-SUPPRESS, E-COMMENT, E-PKG, E-ONETYPE, E-HELPER, E-MAIN, E-PRIMITIVE, E-CLIENT, E-DERIVE, E-COPY, E-FOLD, E-CANEQUAL,
E-EMPTY, E-DEFAULT, E-GLOBAL, E-WILDCARD, E-SERVICE, E-ASSUME, E-CONST, E-THREAD, E-CLOSEABLE, E-MUTABLE, E-FS, E-PROC,
E-NET, E-REFLECT, E-OUT, E-SLEEP, E-CIRCE, E-VERIFIED (Predef's checks, `???`, `sys.error`, Stainless escapes by name,
Stainless outside a verified part), E-INIT (a top-level object's `val` that runs more than a literal, a constructor or
a function), E-ARG (a call of our own method passing positionally two arguments of one type, or a Boolean literal),
E-PREFIX (a type `<Entity><Property>` beside `<Entity>` in its package, components such as `…Service` excepted),
E-FQN (a reference written with its package outside an import; macro expansions are not judged), E-ALIAS (a type alias
of a same-named type of another package).

## Pending

| rule | waits for |
|---|---|
| E-IO, E-PURE, the §5.8 capture canaries (fail with the flag, compile without) | lane B's capture-checking spike |
| E-VERIFIED's Stainless canaries, M-VERIFY, the check projects, `stainless.conf`, the cache rule | lane B's Stainless spike (D22, D24) |
| E-SMART, E-PROBLEM, E-NONEMPTY, E-VOCAB, E-TEXTBRANCH, E-EXTERNAL, E-SCHEMA, E-DOC, E-NULL (D9's `.nn` rule) | done (lane F, `KernelRules`, `DocRules`); E-PROBLEM's "`Fault`/`Unrecognised` built outside the kernel" waits for `Faults` |
| E-CONCEPT (a name defined twice in one part kind spans projects) | done in M-ARCH (lane F: `architecture`'s `ConceptSuite` over the build's generated source layout) |
| E-SQL, E-SQLVOCAB, E-TABLE, E-LIFECYCLE | `util.database` (M1) |
| E-CONTROLLER, E-SURFACE, E-PLUGINCALL, E-HTML, E-STYLE | the operations runtime, the plugin host, the web kernel |
| M-ARCH (the `architecture` project exists, empty) | the registries |
| the M-CHECK scans (comments in SQL, CSS, JS, HTML, shell, Python) | the owner's call on the reused assets: the converter, runtimes, bundle scripts and `style.css` carry comments today, so a scan over the whole tree fails until they are cleaned (or the scan covers only new paths) |

## Findings

1. Scala 3.10.1: `-Wall` with `-Wconf:id=E235:e` fails every `enum` (the compiler's own catch in the enum's synthetic
   code is reported as E235). `-Wall` is dropped; its checks are listed one by one. Upstream issue to open on
   scala/scala3.
2. The stable 3.10.1 accepts `-language:experimental.captureChecking` without `-experimental` for the canaries' code;
   lane B confirms with the libraries.
3. `chimp-server` 0.6.0 depends on `circe-generic` (E-ALTERNATIVE) and on Apache httpclient, sttp-apispec and
   softwaremill tagging. `circe-generic` is excluded from it; M1 must show the MCP endpoint works without it.
4. Kindlings' policy scopes are prefixes: `com.histmersion.domain.*.stored` cannot be written, so an infra part's
   scope is `<area root>.stored`. A wildcard scope is a Kindlings feature request.
5. sbt 2 compiles only `project/*.scala` by default; `project/plugins.sbt` adds `project/enforcement`. Setting
   positions of `.scala` build code are file names only, so the hand-setting check matches `.sbt` files.

## Open questions for the owner

1. Package roots: the plan uses both `com.histmersion.kernel.capability` and "only boundary and verified code under
   `kernel`". Chosen: `newtype` → `com.histmersion.kernel`, `domain-kernel` → `com.histmersion.domain.kernel`,
   `wire-kernel` → `com.histmersion.api.kernel`.
2. E-CONST exempts verified parts (the year bounds ±1,000,000 are proved constants); the plan says config parts and
   tests only.
3. The supporting areas' parts and visibility are read from `design/modules.md` §3: each sees the ones before it;
   database, runtime, storage, process and http have no wire or surface part.
4. E-FS and E-PROC allow the tool projects (the canary runner reads files).
5. The signature check passes with a warning while the base branch names no enforcement key (bootstrap).

## Owner steps

1. **Enforcement key** (D4): superseded by `integrity.md` (a FIDO2 SSH signing key; `owner-fingerprints` with its
   `SHA256:` fingerprint and `allowed_signers`, committed signed with it).
2. **Ruleset on `next`**: `gh api repos/histmersion/histmersion/rulesets -X POST --input
   .github/enforcement/ruleset-next.json` (no deletion, no force push, linear, signed, required checks `format`,
   `build`, `build-canaries`, `integrity-base-rules`, `integrity-base-canaries`, no bypass actors; the signature job
   is required on `master` only, `ruleset-master.json`, see `integrity.md`). The existing "Linear signed" ruleset stays.
3. **Hook**: once M0's enforcement has landed, add to the research workspace's and `next`'s `.claude/settings.json`
   a `PreToolUse` entry (matcher `Edit|Write|NotebookEdit|MultiEdit|Bash`) running
   `.claude/hooks/deny-enforcement-edits.sh`.
4. Decide the open questions above.

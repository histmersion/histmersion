# Architecture decision records

Code in this repository carries no comments; next enforces that rule without a count or baseline.
What a comment used to say goes to one of three places:

- what the code does: its names, types and structure (rename, extract, introduce a type);
- a shortcut, workaround or "for now": an issue that describes the proper fix;
- an important, non-obvious decision (why this design, a constraint, an invariant, an external quirk): a record here.

Each record is short and stands on its own, in the MADR shape:

```markdown
# NNNN. Title

- Status: accepted | superseded by NNNN
- Date: YYYY-MM-DD

## Context
What forces the decision: the constraint, the external behaviour, the problem.

## Decision
What was decided, stated as the rule the code follows.

## Consequences
What follows from it, good and bad, and what would change it.

## Code
The files (and functions) that implement it, so a reader of the code can find the reason and the reverse.
```

Every record has a number no other record has, and a new record takes the next free one (`scripts/docs/numbering.py`,
run by the docs check). A record keeps its number; the four that shared theirs with an older record (0018 and 0066–0068)
were given 0119–0122. A record that no longer holds is marked superseded rather than edited into a
different decision. Group related decisions into one record; one record per comment is too fine.

## Rewrite status

[The target design](https://github.com/histmersion/histmersion/blob/next/rewrite/design/README.md#adrs-the-design-inherits-unchanged) states which decisions
next inherits. Old Code sections remain historical pointers, not claims about next's module paths. The complete
[M11 audit](https://github.com/histmersion/histmersion/blob/next/rewrite/m11/docs-audit.md#inherited-adrs) accounts for every master record, including the two
records once numbered 0018 (now 0018 and 0119). Packaging records remain binding requirements pending their M11 implementation evidence.
0017, 0020, 0023 and 0032 are superseded by next's enforcement without suppressions; 0041's old refactor machinery
has nothing left to govern. Year arithmetic in 0010 is sharpened by D5: historical years have no year zero.

| Record | Title |
|---|---|
| [0001](0001-bundle-install-links-locally.md) | The bundle links its server on the installing machine, with a prebuilt fallback |
| [0002](0002-macos-local-signing-identity.md) | macOS binaries are signed with a stable local identity, untrusted by default |
| [0003](0003-gpg-provenance-at-service-start.md) | Optional GPG provenance, verified at every service start |
| [0004](0004-sloth-output-is-verified.md) | Sloth's rewritten bytecode is verified, and broken classes restored |
| [0005](0005-relocatable-bundled-runtimes.md) | The bundled runtimes are self-contained and relocatable |
| [0006](0006-installer-keeps-user-settings.md) | The installer keeps the user's settings |
| [0007](0007-shell-scripts-bash32-and-isolated-tests.md) | Shell scripts run on Bash 3.2, and their tests never touch the user's machine state |
| [0008](0008-plugin-authoring-against-the-bundle.md) | Plugins are authored against the bundle's own Maven repository |
| [0009](0009-newtype-kernel.md) | One newtype kernel gives every concept its instances, and conversions follow Iron |
| [0010](0010-value-conventions.md) | Conventions of the shared values and vocabularies |
| [0011](0011-test-plugin-fixtures.md) | Test plugins prove one property each, with no network |
| [0012](0012-developer-build-and-test-tooling.md) | Developer build and test tooling |
| [0013](0013-ocr-converter.md) | The OCR converter is a stateless Python sidecar |
| [0014](0014-cli-exit-codes-and-following-work.md) | The CLI's exit code follows the problem, and following server work is bounded |
| [0015](0015-web-bundle-build-identity.md) | The page and the server agree on the web bundle's build |
| [0016](0016-server-pages-on-api-html.md) | The server's pages are built from api.Html, and search marks only text |
| [0017](0017-ratchet-checker-scope.md) | What two ratchet checkers count: newtype companions and test suites |
| [0018](0018-structured-log.md) | The structured log: one writer, a table and rolling files under the same ids, traced on the thread |
| [0019](0019-newtype-wire-codecs.md) | Unconstrained newtypes cross the wire unchecked; only they take a text codec |
| [0020](0020-checker-scope-lifted-instances-and-own-names.md) | What two more ratchet checkers count: lifted newtype instances and a file's own type names |
| [0021](0021-stall-watchdog-interrupts-before-killing.md) | The stall watchdog interrupts a run before it kills its processes, and a stalled run checkpoints nothing |
| [0022](0022-process-session-output-read-to-end.md) | A process session's output is read to the end before its exit is reported |
| [0023](0023-guideline-metric-redefinitions.md) | Guideline metric redefinitions, and how a redefinition's count is proven (superseded by 0032) |
| [0025](0025-map-markers-drawn-on-a-canvas.md) | The map's point markers are drawn on a canvas; their elements stay as the accessible proxies |
| [0026](0026-wire-enums-and-schemas-from-one-config.md) | A wire enum of words is a string; codecs and schemas read one config, and a refused input is a problem |
| [0027](0027-booleans-are-enums-and-passed-by-name.md) | A state is an enum, and a Boolean left is passed by name |
| [0028](0028-declared-proxy-client-address.md) | A declared proxy's reported client address decides, read from the right and failing closed |
| [0029](0029-named-provenance-on-every-created-record.md) | Every created record names its creator: the person, or a named (plugin, workflow, agent) |
| [0030](0030-problem-cases-collapse.md) | Problem cases collapse into parameterised homes; old stored entries are translated on read |
| [0031](0031-ci-on-linux-bundles-on-demand.md) | Every PR check runs on Linux; the per-platform bundles are built on demand |
| [0032](0032-lint-rules-with-in-source-suppressions.md) | The checks are stateless lint rules; a finding is fixed or tolerated in the source, with a reason |
| [0033](0033-sbt-kubuszok-and-build-time-ledger-sites.md) | The build follows sbt-kubuszok; the ledger sites are written by the build, once, before any test JVM |
| [0034](0034-dependency-versions-and-library-alignment.md) | Dependency versions follow the libraries built on them, and their quirks are met in one place |
| [0035](0035-native-image-build-and-jdk-constraints.md) | The native images are built by a task of our own, and the code avoids what native-image and the JDK break |
| [0036](0036-persistence-on-postgres-jdbc-and-magnum.md) | Persistence on Postgres through JDBC and Magnum: pools, planner-shaped SQL and safe writes |
| [0037](0037-security-boundaries.md) | Security boundaries: what a model may reach, what a browser may send, what a page may load |
| [0038](0038-fetching-and-upstream-quirks.md) | Fetching runs as one chain, and each upstream's quirks are met in its own client |
| [0039](0039-web-page-and-browser-quirks.md) | The web page meets each browser's quirks in one place, and the browser tests name what an engine cannot measure |
| [0040](0040-concurrency-processes-and-failure-at-the-edges.md) | Concurrency, child processes and failures at the process edge |
| [0041](0041-refactor-tooling-quirks.md) | The refactor tools read the project's own SemanticDB and back off where Scala 3 refuses an edit |
| [0042](0042-agent-hook-refuses-scripted-edits.md) | An agent hook refuses ad-hoc scripted file edits |
| [0043](0043-base-map-styles.md) | The base map styles: OSM Carto's readable map and a Patterson-style physical map |
| [0044](0044-scoped-process-working-directories.md) | Storage lends process working directories as tracked capabilities |
| [0045](0045-raster-byte-buffers-under-separation-checking.md) | Raster codecs use buffers at the Java compression boundary and bound decoded allocations |
| [0046](0046-typed-operation-inputs-and-outputs.md) | Operations preserve typed codecs across HTTP, MCP and clients |
| [0047](0047-host-owned-core-budget.md) | CORE spending is persisted by the host and shared with its callers |
| [0066](0066-map-tile-predicates-and-layer-inputs.md) | Map tiles keep partial-index predicates fixed and resolve only the layer's inputs |
| [0067](0067-worktree-scoped-database-fixtures.md) | Scratch database and query-role identities are isolated by worktree and suite |
| [0066](0066-http-readiness-before-listener-announcement.md) | Verify HTTP readiness before announcing the listener |
| [0067](0067-initialize-postgis-in-database-sessions.md) | Initialize PostGIS in database sessions |
| [0068](0068-page-media-keys-before-metadata.md) | Page media identifiers before fetching metadata |
| [0069](0069-retain-duplicate-figure-write-effects.md) | Retain duplicate figure write effects and source revisions |
| [0070](0070-operation-caller-surfaces-and-tool-arguments.md) | Carry operation caller surfaces and declared tool argument names |
| [0071](0071-semantic-link-storage-and-picture-identities.md) | Store semantic links and contribute picture identities |
| [0072](0072-resolve-created-bookmark-views-before-writing.md) | Resolve created bookmark views before writing |
| [0068](0068-share-site-tile-projections-and-period-selection.md) | Share site tile projections and period selection |
| [0074](0074-publish-converted-source-figures.md) | Publish converted source bodies and figures together |
| [0075](0075-prepare-verified-runtime-jars-for-ci-native-images.md) | Prepare verified Runtime jars before CI builds native images |
| [0076](0076-database-of-record-and-the-source-as-unit.md) | The database is the record, the source is the unit of every result, and the CLI only speaks HTTP |
| [0077](0077-domain-map.md) | The domain map: catalogue, library, research, personal, a generic automation engine and supporting areas |
| [0078](0078-plugin-decisions.md) | Plugins: one service, built-in first-party plugins, no unauthorised source in this repository |
| [0079](0079-exchange-and-merge-decisions.md) | What a bundle carries, who decides a merge, and how places will merge deterministically |
| [0080](0080-ai-plans-auto-ingest-and-review-stops.md) | A subscription plan serves only its owner, auto-ingest is opt-in, and review stops on churn that does not converge |
| [0081](0081-web-ui-decisions.md) | The web UI: styling in CSS, MapLibre behind the app's own map interface, settings in the file, Wikipedia last |
| [0082](0082-people-and-access.md) | People and access: four roles, no admin reading of others' notes, agents act as their starter |
| [0083](0083-graalvm-innovation-line.md) | GraalVM follows the innovation line, pinned by SHA-256 |
| [0084](0084-superseded-research-doc-decisions.md) | Superseded decisions of the retired research documents |
| [0085](0085-bound-local-sbt-memory.md) | Bound local sbt memory by concurrency, not by a bigger heap |
| [0117](0117-lean-native-proof-on-ci.md) | The native proof moves from CI to the owner's Mac |
| [0075](0075-decode-agent-attempts-through-magnum-tuples.md) | Decode agent attempts through Magnum tuples |
| [0117](0117-lean-native-proof-on-ci.md) | Lean native-image builder settings for CI's proof build only |
| [0076](0076-retain-named-captures-through-model-execution.md) | Retain named captures through model execution |
| [0077](0077-fence-run-model-tokens-at-admission.md) | Fence run model tokens at admission |
| [0078](0078-own-run-supervision-inside-the-server-scope.md) | Own run supervision inside the server scope |
| [0079](0079-observe-model-progress-at-host-boundaries.md) | Observe model progress at host boundaries |
| [0080](0080-stop-stalled-runs-through-the-owned-worker.md) | Stop stalled runs through the owned worker |
| [0081](0081-retain-queued-run-generations-inside-the-graph.md) | Retain queued run generations inside the graph |
| [0082](0082-pause-between-checkpoints-and-fence-cancellation.md) | Pause between checkpoints and fence cancellation |
| [0083](0083-share-durable-run-operations-across-surfaces.md) | Share durable run operations across surfaces |
| [0084](0084-fence-quota-reports-through-publication.md) | Fence quota reports through publication |
| [0085](0085-canonicalize-durable-run-documents-before-publication.md) | Canonicalize durable run documents before publication |
| [0086](0086-record-code-failures-after-rolling-back-owner-writes.md) | Record code failures after rolling back owner writes |
| [0087](0087-retain-validation-retries-across-run-resume.md) | Retain validation retries across run resume |
| [0088](0088-retain-system-prompt-hashes-on-durable-attempts.md) | Retain system prompt hashes on durable attempts |
| [0089](0089-align-run-pause-and-retry-continuation-with-master.md) | Align run pause and retry continuation with master |
| [0090](0090-retain-complete-structured-step-errors.md) | Retain complete structured step errors |
| [0091](0091-retain-rejected-model-answers.md) | Retain rejected model answers |
| [0092](0092-record-provider-failures-with-observed-progress.md) | Record provider failures with observed progress |
| [0093](0093-recover-run-budgets-from-durable-attempts.md) | Recover run budgets from durable attempts |
| [0094](0094-rebuild-model-admission-after-database-restore.md) | Rebuild model admission after database restore |
| [0095](0095-bind-runs-to-their-registered-program-version.md) | Bind runs to their registered program version |
| [0096](0096-prune-run-traces-through-the-current-lease.md) | Prune run traces through the current lease |
| [0097](0097-run-scripted-checkpoints-in-the-native-self-check.md) | Run scripted checkpoints in the native self-check |
| [0098](0098-retain-reported-model-names-and-filter-configured-models.md) | Retain reported model names and filter configured models |
| [0099](0099-atomic-approval-decisions.md) | Publish final approval decisions atomically with owner effects |
| [0100](0100-read-workflow-facts-before-checkpoint-publication.md) | Read workflow facts before checkpoint publication |
| [0101](0101-decode-agent-attempts-through-magnum-tuples.md) | Decode agent attempts through Magnum tuples |
| [0102](0102-every-caller-authenticates-no-network-is-the-owner.md) | Every caller authenticates: no network is the owner |
| [0103](0103-child-processes-start-from-a-minimal-environment.md) | Child processes start from a minimal environment |
| [0104](0104-every-response-is-contained.md) | Every response is contained; uploaded figures are typed by their bytes |
| [0105](0105-plugin-grants-take-effect-once-approved.md) | A plugin's grants take effect once the owner approved their digest |
| [0106](0106-pin-plugin-requests-to-public-addresses.md) | Pin a plugin's requests to the public addresses its host names (proposed) |
| [0107](0107-retain-named-captures-through-model-execution.md) | Retain named captures through model execution |
| [0108](0108-fence-run-model-tokens-at-admission.md) | Fence run model tokens at admission |
| [0109](0109-own-run-supervision-inside-the-server-scope.md) | Own run supervision inside the server scope |
| [0110](0110-observe-model-progress-at-host-boundaries.md) | Observe model progress at host boundaries |
| [0111](0111-stop-stalled-runs-through-the-owned-worker.md) | Stop stalled runs through the owned worker |
| [0112](0112-retain-queued-run-generations-inside-the-graph.md) | Retain queued run generations inside the graph |
| [0113](0113-pause-between-checkpoints-and-fence-cancellation.md) | Pause between checkpoints and fence cancellation |
| [0114](0114-share-durable-run-operations-across-surfaces.md) | Share durable run operations across surfaces |
| [0115](0115-fence-quota-reports-through-publication.md) | Fence quota reports through publication |
| [0116](0116-canonicalize-durable-run-documents-before-publication.md) | Canonicalize durable run documents before publication |
| [0117](0117-lean-native-proof-on-ci.md) | Lean native-image builder settings for CI's proof build only |
| [0119](0119-research-state-from-stored-attempts.md) | The research state is computed from stored, typed acquisition attempts |
| [0120](0120-http-readiness-before-listener-announcement.md) | Verify HTTP readiness before announcing the listener |
| [0121](0121-initialize-postgis-in-database-sessions.md) | Initialize PostGIS in database sessions |
| [0122](0122-share-site-tile-projections-and-period-selection.md) | Share site tile projections and period selection |
| [0123](0123-release-bundles-built-on-the-owners-mac.md) | Release bundles are built on the owner's Mac; CI builds the JVM bundles |
| [0124](0124-secret-vaults-launch-their-cli-through-the-host.md) | Secret vaults launch their CLI through the host and are asked once per generation |
| [0125](0125-server-util-holds-no-scala-allocated-arrays.md) | The server's supporting part hands no Scala-allocated array to Java |
| [0126](0126-link-scala-js-in-batch-mode-on-ci.md) | Link Scala.js in batch mode on CI, so the sbt server keeps no linker state |
| [0128](0128-stream-bundle-exports-with-gzip-keep-alive-flushes.md) | Stream bundle exports from the first byte, with gzip flushes while the entries are read |
| [0128](0128-workflow-floor-canvas-over-declared-flows.md) | The workflow floor draws declared flows on a canvas, with buttons for the keyboard |

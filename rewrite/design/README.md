# Target design

The design the new application is built to, from the first commit. It is the current guidelines (AGENTS.md rules
1–14, the register's G1–G125, the reviews of 17 and 19 November, the owner's answers E30–E43) and the ADRs, made
physical: wherever a rule can be a module boundary, a visibility modifier or a type, it is one, so that
`../enforcement.md` has a mechanism for it that cannot be argued with.

| file | what it decides |
|---|---|
| [modules.md](modules.md) | the sbt projects, the four parts of every area, the allowed-dependency graph, the library allow-list per part |
| [kernel.md](kernel.md) | newtypes without a public unwrap, the boundary instances, problems and outcomes, years, time, ids, secrets, markup, revisions, non-empty collections, Chimney |
| [features.md](features.md) | package by feature, services and their twins, controllers as the one parse boundary, the operation registry, principals and permissions, contributions between domains |
| [persistence.md](persistence.md) | the schema the new app adopts, transactions as capabilities, repositories, stored JSON shapes, lifecycles, vocabularies in the database |
| [runtime.md](runtime.md) | concurrency, the one background runtime, configuration and reload, files and processes, the structured log, the native image |
| [plugins.md](plugins.md) | the SPI, grants, the attenuated context, the guard, the host, first-party plugins, CLI and web contributions |
| [web.md](web.md) | the Scala.js client: one request type, typed state, the DOM boundary, CSS tokens, entitlements in types |
| [capabilities.md](capabilities.md) | capture checking (owner, 2026-12-04): what the sources say, compiler and flags, the capabilities (scopes and forks, resources, transactions, I/O, grants, secrets), what they replace, the M0 spike, which projects, risks |
| [agents.md](agents.md) | the AI agents under TACIT's model: tool grants as capabilities per role, agents read and people write, TACIT itself as a later runtime, the rewrite's own coding agents |
| [mcp-redesign.md](mcp-redesign.md) | proposal (2026-12-22, after M9): the MCP surface regrouped by what agents do, as a projection of the operations; toolsets, batched reads, budgets, structured errors, the roles' grants and a migration path |
| [post-cutover.md](post-cutover.md) | proposal (2026-12-23, M13+): corpus chat (#696), artifacts (#697) and the goal kanban board (#475) against next's engine, operations and windows; slices, estimates, owner questions, risks |
| [server-modules.md](server-modules.md) | plan (2026-12-23, after M9): the server split into ten parts by domain in one direction (util, automation runs and agents, catalogue, media, library, research, personal, data, the root), the composition divided per part, tests following their domains, every server compile unit under 700 KiB for the 4 GB heap; cycles, enforcement changes, twelve PRs |
| [source-places.md](source-places.md) | proposal (2026-12-23, after the M12 perf audit): the derived `(citekey, place_id)` and `(citekey, label)` tables, kept by triggers, for the places facet's first call and the regional histogram; live measurements, write cost, backups, bundles, rollback |
| [verification.md](verification.md) | Stainless (owner, 2026-12-04): what the sources say, why the verified code is compiled twice, what is verified and what is not, the verified parts, the boundary with unverified code, running it, the M0 spike, risks |
| [dependencies.md](dependencies.md) | Kindlings first (owner, 2026-12-04): the rule, every concern's choice, what stays outside the family and why, how it is checked |

## Principles

1. **The current app is the specification.** Behaviour is reproduced from the inventory (`../inventory/`), proven by
   the oracles and contract snapshots, and changed only by a recorded decision (`../migration.md` §6).
2. **A rule is a mechanism or it is a review item.** Every rule in `../enforcement.md` names how a violation fails the
   build. There is no annotation, list or count that lets a violation in. A rule that cannot be checked is listed as
   such, with how to shrink it.
3. **Physical before logical.** A layer or domain that must not see another is a separate sbt project that does not
   depend on it. Package-private visibility guards what one project holds. Types guard the rest (a write needs a
   `WriteTx`, a handler needs `Granted[P]`, a raw value needs a boundary instance), and capture checking makes those
   capabilities unable to outlive their scope (`capabilities.md`).
4. **The data is the only compatibility constraint.** Wire shapes, CLI output, plugin SPI and the Flyway history of the
   new code may change (owner, 2 Nov: no compatibility engineering). The live database, the data directory and the
   user's configuration carry over unchanged and are proven to (`../migration.md`).
5. **Direct style.** Scala 3 (`-source:future`), Ox for structured concurrency, no effect monad. Immutable by default,
   pure where the work is a transformation, `Either` for expected failures.
6. **Libraries stay.** Tapir on netty-sync, Chimp for MCP, Magnum 2 on pgjdbc and HikariCP, Flyway, Kindlings
   (jsoniter-scala, tapir schemas, sconfig, optics), Iron, Chimney with chimney-iron, Laminar with MapLibre, scribe,
   GraalVM native-image, sbt 2 with sbt-kubuszok. The rewrite changes the structure, not the stack; each library's
   quirks are already recorded (ADRs 0034–0040). Where a concern has a Kindlings module it is the choice, and a gap in
   Kindlings or Hearth is fixed upstream (`dependencies.md`); the additions are `kindlings-diff`,
   `kindlings-fast-show-pretty` (tests), `kindlings-parser`, `kindlings-di` and, if D21 is taken, `kindlings-yaml`;
   Stainless verifies the pure decisions of `verification.md` §3.1 (its library at run time, its compiler and solvers
   at build time only).

## ADRs the design inherits unchanged

The decisions these records describe stay; the new code satisfies them, and the record is updated only to name the
new code it governs: 0001–0008 (bundle, signing, provenance, Sloth, relocatable runtimes, installers, shell scripts,
plugin authoring), 0009 and 0019 (the newtype kernel and its wire codecs, sharpened in `kernel.md`), 0010 (value
conventions, except the year question below), 0011 (test plugins), 0012 (developer tooling), 0013 (the converter),
0014 (CLI exit codes), 0015 (web build identity), 0016 (server pages on one markup type), 0018 (the structured log),
0119 (research state from typed attempts), 0021 and 0022 (watchdog order; process output read to the end), 0025 (canvas
markers), 0026 (one config for codecs and schemas), 0027 (states are enums), 0028 (declared proxy), 0029 (named
provenance), 0030 (problem cases and the read-back of old entries), 0031 (Linux CI), 0033 (sbt-kubuszok), 0034–0040
(dependency, native-image, persistence, security, fetching, browser and concurrency quirks), 0042 (the scripted-edit
hook), 0043 (base map styles).

ADRs **superseded** by the rewrite: 0017, 0020, 0023 and 0032 (ratchets, counts, `@tolerated` suppressions) give way to
`../enforcement.md`, which has none; 0041 (refactor tooling) has nothing left to govern.

## Where the guidelines conflict or are vague, and what this plan recommends

| # | conflict | recommendation |
|---|---|---|
| C1 | Rule 13 puts `Implementation` in the service's companion, beside `InMemory`; the physical split (`modules.md`) puts SQL in another project than the service trait. | Keep both: `Implementation` stays in the companion in the model part and runs over the feature's **repository port** (a trait, package-private) and the kernel's `Transactor`; the Postgres port implementation is in the infra part, in the same package, wired by a public `<Feature>Store` facade there. The model part still contains no SQL (the compiler sees to it), and the companion still holds both implementations. |
| C2 | ADR 0010 says the corpus counts years astronomically ("every integer is a year"); the owner answered E42 "without year 0, as historians and the sources count", and G86 asks for explicit semantics. | Domain `Year` is historical (no year 0, BCE negative); astronomical arithmetic is an explicit `Year.Astronomical` with conversions. The data check at cut-over counts stored zero years (`../migration.md` §3) and lists them for the owner before any write; the database's `int8range` stays as stored. Decision D5 in `../README.md`. |
| C3 | Rule 6 allows Scaladoc only on public API of plugin-api and plugin-testkit; G22 says "comments only as plugin-API Scaladoc or a non-obvious external reason". | No external-reason exception: an external reason is an ADR naming the code (as AGENTS.md says). Scaladoc only on the public API of the published modules (plugin-api, plugin-testkit). |
| C4 | Rule 10 says repositories live with their service and are invisible outside the feature; the db suites in the current app read repositories through fixtures in other packages. | Repository ports are `private[feature]`; their contract suites live in the feature's own test package; cross-feature fixtures seed data through the owners' services only (as `InMemory` tests already must). |
| C5 | The operation registry (G72) makes REST, MCP and CLI projections of one definition; AGENTS.md step 5 tolerates "REST but not MCP with a written reason". | An operation declares its surfaces as data (`Surfaces.All` or an explicit subset); the reason is part of the operation's definition and shows in the contract snapshot. It is a product decision, not an exception to a rule: the rule is that every surface is generated from the registry. |
| C6 | G4 "different roles get different types" vs the newtype census's "one concept, one type" (#57). | Entity-parameterised types (`CreatedAt[Run]`, `Id[Source]`), as the owner decided; two parameters of the same type in one method are allowed only when every call names them (`../enforcement.md` rule E-ARG). |
| C7 | The domain must not depend on config (AGENTS.md), yet features need settings; today each domain has its own settings records converted by the server. | Kept: each area's model part declares its settings record (pure types); the config part reads it (`derives ConfigReader` there) and classifies each key live / rebuilt / set-once (G121). |
| C8 | "Every operation is implemented once" vs views that join domains (`server.views`). | A view is an operation of the composition (`server.views`), declared in its own wire part, implemented by calling the domains' services. It is still one implementation. |
| C9 | The register mixes product behaviour into design goals (G124 idempotent POSTs, G85 revisions): they change the wire. | Built in from milestone M1 as part of the operation registry; listed as intended differences at cut-over (`../migration.md` §6). |
| C10 | Booleans: ADR 0027 allows a remaining Boolean if passed by name; the owner's wording prefers enums everywhere. | No `Boolean` in a public signature of a model or wire part (compile error); inside a method a Boolean expression is fine. Wire and settings booleans that the outside world sends stay `Boolean` only in the generated codec layer and become an enum at the parse boundary. |

# Features, services, controllers, operations

## 1. Package by feature

- Packages: `com.histmersion.domain.<domain>.<feature>` (model, infra and surface parts of a domain share the
  feature's package), `com.histmersion.api.<domain>.<feature>` (wire), `com.histmersion.util.<area>.<feature>`,
  `com.histmersion.config.<area>`, `com.histmersion.server.{views,instance}`, `com.histmersion.cli.<domain>`,
  `com.histmersion.web.<place>`. No type in a package root (`domain`, `api`, `server`, `cli`, `web`), no layer bucket
  (G10, G37, G38).
- Every project owns a fixed set of package roots (from the architecture table); a file declaring a package outside
  its project's roots does not compile (E-PKG). That is how "a file is in its feature package" and "nobody declares a
  kernel package to reach a raw value" are the same check.
- What only a feature uses is `private[<feature>]`: repository ports, rows, implementations of interfaces, helpers
  (G11). A public member of a model part that no other project references is a finding the enforcement plugin cannot
  see across projects, so the build runs a cross-project check over the SemanticDB of the whole build (E-VIS) as part
  of `test` in the `architecture` project.
- One top-level type per file, with its companion; a sealed hierarchy is one type (G21).
- A function about a type is a member of its companion or an extension beside it; no free-standing helper objects
  (G3, rule 14). The allowed top-level objects without a same-named type are a closed set the plugin recognises by
  what they extend or contain: a repository (`… extends <Feature>Repository`), an operations catalogue (only
  `Operation` values), a CLI or view group (only handlers), a holder of givens (only givens), a codec of an external
  format (extends a `Format` marker), a `Store` facade (only builds services). Anything else is E-HELPER.

## 2. Services and their twins (rule 13, G16, G17, B4)

```scala
package com.histmersion.domain.library.sources

trait SourceService:
  def get(citekey: Citekey)(using Granted.SourcesRead): Either[Problems, Source]
  def patch(citekey: Citekey, patch: Source.Patch, at: Revision[Source])
      (using Granted.SourcesWrite): Either[Problems, Source]

object SourceService:
  private[sources] def apply(db: Transactor, repo: SourceRepository, clock: Clock): SourceService =
    Implementation(db, repo, clock)

  private final class Implementation(db: Transactor, repo: SourceRepository, clock: Clock) extends SourceService:
    def patch(citekey: Citekey, patch: Source.Patch, at: Revision[Source])(using g: Granted.SourcesWrite) =
      db.write:
        repo.lockedAt(citekey, at).flatMap(found => repo.save(found.patched(patch, g.creator, clock.now())))
    …

  final class InMemory(state: AtomicReference[LibraryState], clock: Clock) extends SourceService:
    …

private[sources] trait SourceRepository:
  def lockedAt(citekey: Citekey, at: Revision[Source])(using WriteTx): Either[Problems, Source]
  def save(source: Source)(using WriteTx): Either[Problems, Source]
```

- The service trait, `Implementation` and `InMemory` are in the model part; `SourceRepository`'s Postgres
  implementation and the public facade `SourceStore.service(db, clock)` are in the infra part, same package
  (design conflict C1).
- **One contract suite per service**, run on `InMemory` and on `Implementation` over a test database (`*_test`, as
  today). The suite is generic over the service; a test that needs the database for any other reason is a contract
  suite of a repository or an SQL snapshot, nothing else (G17).
- **InMemory behaves like the database** (B4): the shared state is an immutable record in an `AtomicReference`; a
  write is a pure function `State => Either[Problems, (State, A)]` applied with `compareAndSet`, so a failed write
  changes nothing (rollback), and the triggers' effects (touch `updated_at`, tombstones, map changes) are pure
  functions applied in the same step. The contract suite checks them on both.
- Generated law suites (G98): every codec round-trips, every row converts both ways, every parser refuses what its
  constraint refuses, every lifecycle accepts exactly its transition table, every twin agrees with its implementation
  on generated operation sequences (scalacheck, Kindlings' derivation of generators).

## 3. Controllers: the one parse boundary

```scala
package com.histmersion.domain.library.sources

final class SourcesControllers(sources: SourceService):
  def patch(input: api.library.sources.Source.PatchRequest)
      (using Granted.SourcesWrite): Either[Problems, api.library.sources.Source.View] =
    for
      request <- input.transformIntoPartial[Source.PatchRequest].asProblems
      patched <- sources.patch(request.citekey, request.patch, request.revision)
    yield patched.transformInto[api.library.sources.Source.View]
```

A controller parses (Chimney partial transform, every refusal kept), calls one service method, converts the answer.
It never calls a repository (G79), never opens a transaction (G78), never reads config or the clock. It is tested
with `InMemory` services, no server.

## 4. The operation registry (G72, G115, G118, G124, rule "one implementation per operation")

An **operation** is declared once, in its area's wire part, and every surface is generated from it:

```scala
package com.histmersion.api.library.sources

object SourceOperations extends OperationCatalogue:
  val patch: Operation[Source.PatchRequest, Source.View, Permission.SourcesWrite] =
    Operation.write(Operation.Id("patch_source"), docs = SourceDocs.patch)
      .rest(Method.PATCH, path"/api/sources/${Source.citekey}")
      .surfaces(Surfaces.All)
```

- The documentation (`SourceDocs.patch`) is typed: sentences that state a rule carry a `RuleRef` to the test that
  proves it, and the build fails on a rule sentence without a test (G118).
- MCP inputs are the wire input types, with enums and bounds in the schema and defaults in the declaration (G115).
- A creating operation declares how it is idempotent: by an `Idempotency.Key` field, or `ByNature` with the key
  fields named (G124). A write declares the `Revision` field it compares (G85).
- The server binds handlers per catalogue with an exhaustive match over the catalogue's sealed operation type:

```scala
given Handlers[SourceOperations.Op] with
  def handler[I, O, P](op: SourceOperations.Op[I, O, P]): Handler[I, O, P] = op match
    case SourceOperations.Get   => Handler(controllers.get)
    case SourceOperations.Patch => Handler(controllers.patch)
```

  A declared operation without a handler is a non-exhaustive match, which `-Werror` makes a compile error. REST
  routes, the MCP `tools/list`, the agent toolbox and the CLI's command tree are projections of the registry; the
  contract snapshots (`openapi.json`, `mcp-tools.json`, `cli-help.txt`) are generated from it, so a REST-only or
  MCP-only operation is a visible declaration (`Surfaces`), never an accident.
- The CLI renders commands from the descriptors (`GET /api/commands`, cached; E36): no per-command client code, no
  scallop outside `boundary-cli` and `cli-kernel`. Following a job, `--json` for every answer and failure, and exit
  codes from outcomes are generic (ADR 0014).

## 5. Principals and permissions (G69–G71, G114, E33, E34)

```scala
enum Principal:
  case Person(user: Id[User])
  case Agent(run: Id[Run], definition: Agent.Name, onBehalfOf: Option[Id[User]])
  case System(job: Job.Kind)
  case Anonymous(network: Network.Trusted)

sealed trait Granted[+P <: Permission] extends Authority:
  def principal: Principal

object Granted:
  final class SourcesWrite @publicInBinary private[grant] (val principal: Principal)
      extends Granted[Permission.SourcesWrite]
  object SourcesWrite:
    inline def apply(principal: Principal): SourcesWrite =
      Minting.atOperations()
      new SourcesWrite(principal)
  …
```

As built (`domain.kernel.grant`, the owner's pick of `../spikes/granted.md`, design 3): one plain final class per
permission (never a case class or an enum case, whose companion keeps a public `fromProduct`), its constructor private
to the kernel's `grant` package, minted only through its inline factory. The factory's Hearth macro
(`Granted.Minting`) aborts the expansion unless the calling code is in a `com.histmersion.operations` package (which
only `operations` may declare, E-PKG) or in a test source, with its own message; the check is in the factory's own
expansion, not in an evidence parameter a caller could fill with `???`. `Principal` and `Permission` (marker types,
one per permission) are in the kernel beside it; each area adds its permissions and their cases as its operations land.

`Granted[P]` is a capability (`capabilities.md` §3.5): lent to a handler for one request, it cannot be kept in a
longer-lived object, returned, or captured by a fork that outlives the request. An agent's tools get a narrower
capability of their own (`agents.md` §2).

- Authentication runs in the registry, in this order: Host/Origin check (G71), run token → `Agent`, personal access
  token → `Person`, session cookie with CSRF header → `Person`, the local token file (the CLI and the MCP shim) →
  the owner, a trusted network → its configured role, otherwise `Anonymous`. Netty handlers do not authenticate.
- `Permission` is a closed enum (about 25 values); a role is data in settings (`people.roles.<name>`); an agent's
  authority is its definition's tools mapped to permissions intersected with the starting person's; scheduled runs act
  as `System` with a configured role (E34).
- `Granted[P]` is minted only by the registry's `Authorizer` (the factory's macro check above); a service
  method that writes requires it, so a handler without the check does not compile. A service names the **case**
  (`using Granted.SourcesWrite`), never `Granted[Permission.SourcesWrite]`: the type parameter is erased, so a cast of
  another grant to `Granted[P]` would pass, while a cast to the final case class fails at the call. `Self` (a person's own marks) is
  minted only from `Principal.Person`.
- `GET /api/session` returns the principal's permissions and the operation ids it may call; `tools/list` and the CLI's
  command tree show only those; the web page needs `Allowed[P]` evidence to build a control that calls an operation
  with permission `P` (`web.md`).
- The operation → permission table is a generated snapshot the owner reviews; the G70 matrix test proves that every
  operation refuses a principal without its permission.

## 6. Contributions between areas

A lower area defines an interface; a higher area implements it in its model part; the composition registers it. The
lower area never names the higher one.

| interface (owner) | contributed by | what it carries |
|---|---|---|
| `WorkflowDefinition` (automation) | library, research, automation | roles, allowed tools per role, steps, answer schemas, settlement through the contributor's own services |
| `ToolContribution` (automation) | library, research | an agent tool: its input type, description, a call into the contributor's service with `Principal.Agent` |
| `ManagerKindDefinition`, `ObjectiveProgress`, `ProposalEffect`, `SubjectEffect` (automation) | library, research | manager kinds, a goal's measure, what approving a proposal does |
| `JobKinds` (util.jobs), `AliasTables` (util.identity) | every owner | job kinds with their detail rendering; alias tables |
| `DataContribution` (util.data) | every owner | tables, stores, carried kinds, merge rules, mirror notes, caches, maintenance tasks, checks with safe fixes, figures |
| `MapLayer`, `PassageSource` (catalogue) | media, library | the pictures' map layer; the sources' texts for event linking |
| `SourceReferrer` (library) | research, media, automation | what to do when a source is renamed or deleted, in the library's transaction |
| `Referable` (personal) | every domain | how a bookmarked or noted item is titled and resolved |

A registry's order is the composition's (`EngineContributions`, `Deps.data` today), declared once in `server`.

## 7. Views

An answer that joins several domains (an event's or place's card, About, Activity, the research state, the 360° data
view, `resolve`) is an operation of `server.views`, implemented by calling the domains' services. No domain assembles
another domain's data for display.

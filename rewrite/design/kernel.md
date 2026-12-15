# Kernel types

The kernel makes the value-level rules (G1, G2, G6, G8, G44, G45, G53, G60, G64, G67, G73, G86, G88, G96, G100,
G101) properties of types, so that the wrong code does not compile instead of being found afterwards.

## 1. Newtypes: no public way to the raw value

```scala
package com.histmersion.kernel

import io.github.iltotore.iron.*

trait Newtype[A, C](using RuntimeConstraint[A, C]):
  opaque type T = A :| C

  inline def apply(inline literal: A): T =
    compiletime.requireConst(literal)
    literal.refineUnsafe[C]

  protected inline def unwrap(value: T): A = value
  protected inline def wrap(refined: A :| C): T = refined
  protected def refine(raw: A): Either[Refusal[T], T] = raw.refineEither[C].left.map(Refusal(typeName, _))

  private[kernel] final def raw(value: T): A = value
  private[kernel] final def parse(raw: A): Either[Refusal[T], T] = refine(raw)

  given CanEqual[T, T] = CanEqual.derived
  given (using base: Ordering[A]): Ordering[T] = Ordering.by(unwrap)
  def typeName: TypeName
```

- **There is no `.value`.** A companion reaches its own raw value through `unwrap`/`wrap`/`refine` (protected: only the
  companion, which is the subclass), so every domain operation on a type is written on its companion (G3, G49).
- **Building from a literal works anywhere** (`Citekey("hattusa_1990")`), checked at compile time; building from a
  runtime value does not compile outside the companion (`requireConst` fails with "expected a constant value").
- **The boundary is the only other door.** `raw` and `parse` are `private[kernel]`; the lifted instances in the
  `boundary-*` projects (package `com.histmersion.kernel.boundary.<library>`) are the only code under `kernel`
  besides the newtype trait and the proved decisions of `kernel-verified` (`com.histmersion.kernel.verified`,
  `verification.md`), and the enforcement plugin refuses a `package com.histmersion.kernel…` clause in any
  other project (`../enforcement.md` E-PKG). The package roots (coordinator call, 2026-12-04): `newtype` →
  `com.histmersion.kernel`, `domain-kernel` → `com.histmersion.domain.kernel`, `wire-kernel` →
  `com.histmersion.api.kernel`, `boundary-<x>` → `com.histmersion.kernel.boundary.<x>`, a verified part →
  `<its model root>.verified` (`kernel-verified`: `com.histmersion.kernel.verified`). A wire record, a row or a setting therefore gets its codec from the
  base type's codec, never by hand (G45).
- **Client copies are unconstrained.** A newtype in a wire part is `Newtype[A, Pure]` (G8); the enforcement plugin
  refuses any other constraint there (E-CLIENT). The server checks once, where a wire value becomes a domain value
  (§6).
- **One concept, one type; roles by entity.** `Id[E]`, `CreatedAt[E]`, `Revision[E]` are parameterised by a phantom
  entity type (`Id[Source]` and `Id[Run]` do not compare, #57). A newtype that checks nothing and duplicates a base
  type's meaning is still a newtype: the point is the name.
- **Equality is checked.** `-language:strictEquality` with the companion's `CanEqual[T, T]`; records and enums
  `derives CanEqual` (G53, G67).
- **Changed by the M0 spike (2026-12-04, `../spikes/require-const.md`):** the sketch's `compiletime.requireConst(literal)`
  does not compile for a generic `A`, and an inline match with a cast is not constant-folded; `apply` calls a macro (on
  Hearth, in `newtype`) that refuses any argument that is not a literal, then Iron's compile-time refinement checks the
  literal. A runtime value is refused for `Pure` newtypes too.
- **As built (M0, `modules/newtype`):** `Newtype.Macros` is a Hearth `MacroCommonsScala3`. Hearth reads a constant
  through an `ExprCodec[B]`, which a generic `A` does not have, so the macro dispatches on the base type: for each
  type with literals (`String`, `Int`, `Long`, `Double`, `Float`, `Short`, `Byte`, `Char`, `Boolean`) it compares
  `Type[A] =:= Type[B]`, upcasts the argument and asks Hearth's built-in codec for its constant. A runtime value fails
  with "a newtype is built from a literal; parse … through its companion instead"; a newtype over a type without
  literals (`Instant`, `UUID`) has no literal constructor at all ("… has no literals"). The type's name for a
  `Refusal` is `Newtype.Name`, whose given is a second macro that reads the enclosing companion object. Proved by
  `NewtypeSuite` and the canaries `types/NewtypeFromRuntimePure`, `types/NewtypeFromRuntimeConstrained`,
  `types/NewtypeOverNonLiteral` and `admitted/NewtypeFromLiteral` (a literal compiles in a model part under every
  rule). `CanEqual[T, T]` is `CanEqual.canEqualAny[T, T]` (E-DERIVE refuses a `.derived` call outside `derives`).
- Inline traits (#138) are spiked in M0 (result: not adopted, `../spikes/inline-traits.md`): if `inline trait Newtype` removes the companion's per-instance givens
  without losing the protected unwrap, the kernel adopts it; nothing else depends on the choice.

## 2. Boundary instances (the lifted type classes)

| project | instances (each defined once, for every newtype `N` whose base type has one) |
|---|---|
| `boundary-json` | `JsonValueCodec[N.T]` (constrained types decode through `parse`, `Pure` ones without a check, ADR 0019), `JsonKeyCodec`, tapir `Schema` and the text `Codec` for path and query parameters (`Pure` only) |
| `boundary-db` | Magnum `DbCodec[N.T]` (a constrained column decodes through `parse`; a stored value that fails is a `Problem.Stored` naming table and column, never an exception, G68) |
| `boundary-config` | Kindlings' sconfig `ConfigReader[N.T]` (`kindlings-sconfig-derivation`, the type the config parts derive) through `parse`, the refusal naming the key |
| `boundary-faults` | `Faults`: a `NonFatal` exception becomes the `Problem` `Fault`, the only place outside text enters a problem (§4); JVM |
| `boundary-cli` | scallop `ValueConverter[N.T]` (`Pure`: the CLI only carries values) |
| `boundary-http` | the one place a `Secret` becomes an outgoing request's header (sttp's `Header`), as the request leaves `util.http`; the only edge to it is `util-http-infra`'s; JVM |
| `boundary-dom` | reading and writing a newtype to a DOM attribute, a CSS custom property or an input's value (JS). As built (M0): `DomValue[T]` lifted from the base's `DomText[A]` through `parse`, with `writeAttribute`/`readAttribute`, `writeProperty`/`readProperty`, `writeInput`/`readInput`; an absent attribute or property is `None`, unreadable text a `Refusal` naming the newtype; its suites run on jsdom |
| `boundary-text` | `Show[N.T]` for rendering into Markdown, HTML text and log lines |

A wire record, row, setting or command gets these by derivation; no hand-written given exists outside these projects
(the enforcement plugin refuses a `given` of a codec type elsewhere, E-DERIVE).

**As built (M0).** Every newtype companion gives `Newtype.Lift[T, A, C]` (`newtype`), an evidence whose `raw` and
`parse` are `private[kernel]`: a boundary project, under `com.histmersion.kernel.boundary`, lifts a base instance
through it once for every newtype, and no other code can read the raw value through it (type canary
`LiftOutsideKernel`). `boundary-json`'s `NewtypeJson` holds the lifted `JsonValueCodec`, `JsonKeyCodec` and `Schema`
(the base type's schema) for every newtype, the path and query `Codec` for `Pure` ones only (a constrained newtype has
none), and the base codecs of the newtypes' base types; a refused value fails the read with the newtype's name and the
constraint's reason (`NewtypeJsonLawSuite`, JVM and JS). `boundary-text`'s `Show` is the rendering type class, its
lifted instance in its companion (`ShowLawSuite`). A `Pure` newtype is carried without a check through `Lift.carry`,
which needs the evidence `C =:= Pure`: `boundary-cli`'s `NewtypeCli` (scallop's `ValueConverter`) and `boundary-db`'s
`NewtypeDb` (Magnum's `DbCodec`) lift only `Pure` newtypes in M0. A constrained column must report a stored value it
refuses as a problem naming its table and column. As built in M1: `NewtypeDb.checked` lifts it and throws
`StoredRefusal` (table and column from the result set's metadata) on a refused value; `util.database`'s `Sql.rows` and
`Sql.streamed` answer `Either` and turn it into `DatabaseProblem.Unreadable(table, column)`. `TextArrayDb` crosses
`text[]` as `Vector[T]` of a newtype over `String`; `PeriodDb` crosses the kernel's `Period` as `int8range` through
`kernel-verified`'s `Int8Range.upperOf`/`endOf` (a NULL, empty, unbounded or year-0 range is the same problem).

## 3. Records: parse, don't validate

- A record with an invariant has a private constructor and a smart constructor returning `Either[Problems, X]`
  (`Period.from(start, end)`); Scala 3 makes `apply` and `copy` private with it (G6).
- A record built from already-valid parts has a public constructor and no smart constructor.
- No default arguments in wire records (G64): a caller states every field; an optional field is an `Option`, a
  defaulted input is defaulted once, in the operation's declaration, and shows in the schema (G115).
- Updates of one field go through Kindlings optics, not `.copy` (G19); folds that rebuild a value per element are
  `@tailrec` loops (G20).

## 4. Problems and outcomes (G60, ADR 0014, ADR 0030)

```scala
enum Outcome:
  case Usage, Refused, Unreachable, NotFound, Conflict, Unavailable, Fault, Unknown

trait Problem:
  def outcome: Outcome

enum SourceProblem extends Problem:
  case Missing(citekey: Citekey)
  case CitekeyTaken(wanted: Citekey, holder: Citekey)
  case Stale(citekey: Citekey, expected: Revision[Source], found: Revision[Source])
  def outcome: Outcome = this match
    case Missing(_)            => Outcome.NotFound
    case CitekeyTaken(_, _)    => Outcome.Conflict
    case Stale(_, _, _)        => Outcome.Conflict

type Problems = NonEmptyVector[Problem]
```

- Each area owns its problem enum in its model part; a case exists only where something branches on it, its status
  differs, or its data has a shape (ADR 0030). Fields are newtypes or enums, never free text (G60, E-PROBLEM).
- **No problem is built from a string.** The one case that carries outside text is `Fault`, built only by the
  boundary's `Faults.of(NonFatal)` and by the stored-entry reader (`Unrecognised`) — both in kernel packages.
  **As built (M0, `boundary-faults`):** `Fault(failure: Fault.Failure, detail: Option[Fault.Detail])` in
  `domain.kernel.problem` (the failing class and its message, `Pure` newtypes); `Faults.Caught` is an extractor that
  matches only a `NonFatal` failure, so a catch reads `case Faults.Caught(fault) => Left(fault)` and no fatal error can
  become a problem. E-PROBLEM refuses `Fault(…)`/`new Fault(…)` (and `Unrecognised`, once the stored-entry reader
  brings it) anywhere but a kernel package, a boundary or the type's own file; canary
  `compile/E-PROBLEM/library-infra/FaultBuilt`. `Faults.last(…)` for the process edges (`../enforcement.md`) comes
  with `util.runtime` (M1).
- `Outcome` maps totally (exhaustive matches) to the HTTP status, the MCP `isError` flag and the CLI exit code
  (1–8), in `operations` and `cli-kernel`. A refusal is never a successful result (G116).
- The sentence of each case is a `Wording[P]` instance in the area's wire part; a sentence ledger test pins them.
- Stored problems are entries `{group, case, data, text}`; the infra part's reader translates former cases
  (`Answer.translations`) and reads every entry of the frozen `problem-entries-v1.json` from the current app.
- Every problem is kept: problems accumulate in `Problems`; nothing keeps "the first" (G60 FirstProblem).
- Plugins have their own small error type (`plugins.md` §2), translated by the host's guard.

## 5. Shared values

| type | decision |
|---|---|
| `Year` | historical numbering, BCE negative, **no year 0** (E42, G86), constraint `Not[StrictEqual[0]]`; `Year.Astronomical` for arithmetic, with the explicit `±1` shift; `Int.MinValue` and overflow are refused by the constraint `GreaterEqual[-10_000_000] & LessEqual[1_000_000]` (the owner's D5 bounds, 2026-12-11; a `YearSpan` reaches ±11,000,000, covering the earliest year to the latest); the conversions and the bounds are **proved** by Stainless in `kernel-verified` and the constraint's run-time test calls the proved predicate (`verification.md` §3.1, §5) |
| `Period` | private constructor, `start ≤ end`, inclusive bounds; the database's `int8range` upper bound is read as `upper − 1` in `boundary-db` only, through the encoding `kernel-verified` proves is the identity on every bounded period; the period operations are proved to keep `start ≤ end` |
| `LatLon`, `Latitude`, `Longitude` | WGS84 degrees, as ADR 0010 |
| `Instant` | time below the wire is `java.time.Instant` (G101), never text; read from an injected `Clock` (G12, G88) |
| `Id[E]` | UUIDv7 from an injected `IdSource` (G88); never `UUID.randomUUID()` |
| `Revision[E]` | the optimistic-concurrency token of an entity (G85); every patch and put input carries the revision it was read at |
| `Secret` | no `toString` content, no codec, no `Show`, no `CanEqual` (G73); revealed only inside `boundary-*` and `util.http`'s request signing through `Secret.reveal(using Secret.Use)`, whose given only those projects can mint; like TACIT's `Classified[T]`, `map`/`flatMap` take only pure functions (`A -> B`), so a secret can be transformed but not sent anywhere (`capabilities.md` §3.6) |
| `Html` | one markup type in `wire-kernel`; built only by `html"…"`, which escapes every spliced text and splices only `Html` (G96, ADR 0016) |
| `Creator` | the person or the (plugin, workflow, agent) that created a record (ADR 0029); taken from the `Principal`, never passed by hand |
| `Absent` | "no value" is `Option`, never an empty string (G100); a `Pure` text newtype refuses `""` only where the domain says so |
| `Paging` | `domain.kernel.paging` (not `Page`: E-CONCEPT, the settings page is `util.settings.Page`): a `Paging.Size` of 1 to 1000 and a `Paging.Offset` never negative; `paging.of(rows)` answers `Paging.Paged(items, total)`, `size.first(rows)` a list's first rows; taken by dropping and taking, so nothing can overflow; the page arithmetic a client needs (next offset, last page) is proved in `kernel-verified` in M3 |
| `Words` | `com.histmersion.kernel.Words` (the `newtype` project): a query newtype's text folded (`Locale.ROOT`) into words; `words.found(records)(texts)` keeps the records whose texts hold every word; a text is `Words.text(newtype)`, read through the newtype's `Lift` inside the kernel, so no domain code reads a raw string to search it |

**As built (M0).** An entity-parameterised newtype extends `EntityNewtype[A, C]` (`newtype`): `opaque type T[E]`, the
same protected and `private[kernel]` doors as `Newtype`, `CanEqual` only between the same entity, and a
`Newtype.Lift` per entity, so the boundaries lift it unchanged. `Id[E]` (`domain-kernel`, `entity`) is a `Pure` UUID
built only by `Id.v7(at, random)`, whose bit layout is `kernel-verified`'s `Uuid7`, proved by Stainless to set version
7 and the RFC variant and to keep the millisecond and the random bits (the masks are constants E-CONST admits only in a
verified part); `IdSource` is the port the composition implements (`util.identity`, M1). `Revision[E]` counts from
`Revision.first`. `Secret[A]` is in `newtype` (`com.histmersion.kernel`), so `Secret.Use`'s constructor is
`private[kernel]` and only a boundary can mint it; `util.http`'s request signing reveals through a boundary of its
own, `boundary-http` (M4). `EntityLawSuite`, `SecretSuite` and the capture canary `SecretLeaks`, now on the real type.

## 6. Layers and conversions

- Three model sets: the domain's (model part), the wire's (wire part, `Pure` newtypes, codecs), the database's (infra
  part, rows and `DbCodec`s). A layer reuses another's type only where nothing is in the way (rule 3).
- **Domain → wire** is `transformInto` (Chimney): constrained → `Pure` of the same name is free (chimney-iron).
- **Wire → domain** is `transformIntoPartial`: `Pure` → constrained goes through the target companion's `parse`
  (chimney-iron is in the kernel package and may call it); every refusal is accumulated and becomes `Problems` with
  outcome `Usage` (400, exit 1) naming each field (G1, G44Conversion). This is the controller's only job besides the
  call (`features.md` §3).
  **As built (M1, `chimney-iron`):** the part `chimney-iron` (package `com.histmersion.kernel.chimney`, a Chimney macro
  extension) is on the compile class path of every part that names Chimney, as a `provided` edge
  (`Architecture.providedEdges`), so no binary carries it. It pairs two `Newtype` companions of the same name over the
  same base: the same constraint rewraps through `Lift.refined`/`Lift.wrapped`, a `Pure` target carries the raw value,
  a constrained target parses in `transformIntoPartial` (the refusal names the newtype) and refuses `transformInto` at
  compile time. `NewtypeExtensionSuite`.
- **Row ↔ domain** is Chimney in the infra part, the same way; a row that fails to parse is a stored-data problem
  (§2), never a silent fallback (G68, A3).
- Codecs, schemas, `DbCodec`s and `ConfigReader`s are requested in `derives` clauses (G18); Kindlings' derivation
  policy is `opt-in` with allowed scopes `com.histmersion.api` (wire), `com.histmersion.domain.*.stored` (infra) and
  `com.histmersion.config` (config) — deriving one anywhere else is a compile error (`../enforcement.md` E-DERIVE).
  The plugin testkit (M4, lane 2) adds one scope of its own, `com.histmersion.plugin.testkit.recorded`: the JSON of a
  recorded HTTP exchange, which a plugin's test writes and replays (`plugins.md` §1, the testkit).
- One `JsoniterConfig` home for codecs and schemas (ADR 0026), given in `boundary-json`.

**As built (M0; shared home in `boundary-json`, owner decision 2026-12-15).**
`kernel.boundary.json.WireConfig.json` is the shared default `JsoniterConfig` (circe-like objects, enums
of words as strings, collections required and empty as empty, unknown fields skipped; E-SCHEMA refuses a second one); a
wire record imports `kernel.boundary.json.WireConfig.given` and `derives KindlingsJsonValueCodec, KindlingsSchema`.
Wire and stored-row codecs share this home, already visible to every infra part and `wire-kernel`;
E-SCHEMA refuses configuration givens elsewhere. Stored rows that must refuse unknown keys import
`kernel.boundary.json.WireConfig.Strict.given`, without a local configuration or fallback. `Outcome` on the wire
(`api.kernel.problem`) is written as its case's name, and `OutcomeWireSuite` proves the schema enumerates exactly the
strings the codec writes. **As built (M4 W1, owner decision 2026-12-05):** a write input (`Source.Put`, `Source.Patch`
and its parts) is decoded strictly: its records live in files of their own (`api.library.sources.Put`, `Patch`, exported
from `object Source`) that import only `WireConfig.Strict.given` — the same settings and schema, with unknown fields
refused and `withSkipNestedOptionValues`, so a field that `null` may clear is `Option[Option[A]]` (absent `None`, `null`
`Some(None)`, a value `Some(Some(a))`) and no code meets a Java null (E-NULL). Encoding a strict write input omits
an absent outer `None` (`withTransientNone`) and retains an explicit clear as `null`; `PatchCodecSuite` proves a
client round trip never turns omission into clearing. Kindlings derives a codec for `A | Null`
but no schema for it. The codec's refusal names only the key; the parse boundary (`Undecodable`, through
`boundary-json`'s `Undeclared`, which walks the body against the input's schema) turns it into master's sentence:
`unknown key 'k' (one of: …)`, the path of a nested object first, and where a misplaced key belongs. `Html` is a case class with a private constructor, built by `html"…"` (literal parts are
markup, a spliced `String` is escaped, a spliced `Html` goes in as it is), `++`, `Html.empty` and `Html.joined`;
`HtmlLawSuite` proves that spliced text never opens a tag, an attribute value or a character reference and reads back
unchanged. `Wording[P]` is the trait E-TEXTBRANCH watches. The first client copy is `api.kernel.time.Year`
(`Newtype[Long, Pure]`: year 0 and any number cross, the server judges); its JSON and schema come from
`boundary-json`. Still to come in `wire-kernel`: the remaining client copies as their domain types land (`Period`,
`LatLon`, `Id`, `Revision`), `Markdown`, the JSON AST, `Operation`/`Surfaces` descriptors and the problem entry (with
the operation registry, M1), and E-HTML's sink rule with `web-kernel`'s `HtmlSink`.

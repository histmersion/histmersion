# Issue #539: arch4s adoption evidence

The audit started from `next-base`, on `arch4s-adopt`, on 2026-12-14. No application
behaviour or database was changed. The brief explicitly requires stopping a rule
whose findings need a design decision. The stopped candidates below are **not
enabled checks**, accepted violations, exemptions, or a baseline consumed by tests.

## Dependency and inputs

arch4s 0.1.0 core, lang, library and importer are test dependencies of `architecture`
only. Coursier resolves them from Maven Central with local Ivy disabled. The Scala
compiler and TASTy inspector are pinned to 3.10.2-RC2: the importer's original
3.9.0 inspector cannot read newer experimental TASTy. `TastyImportSuite` actually
imports next's `TopLevel`, application services, and test contracts.

The build supplies the compiled main and test directories of the JVM application
parts, together with their dependency classpaths. It compiles those products before
inspection. Empty source parts, the enforcement compiler, and the canary compiler
harness are not application inputs. Scala.js shares the JVM wire sources; this
audit does not claim to inspect JS-only client code. Architecture tests run serially
and import all directories in one pass, rather than starting an inspector per JAR.

Sources consulted: [README and example](https://github.com/kubuszok/arch4s),
[installation](https://arch4s.readthedocs.io/en/latest/installation/),
[importing](https://arch4s.readthedocs.io/en/latest/importing/),
[model](https://arch4s.readthedocs.io/en/latest/the-model/) and the published source
JARs through Coursier. `cellar`'s installed launcher names a missing executable.

## Checks already present

- **Twins:** E-SERVICE in `TypedRules.scala` checks `…Service` traits, their private
  `Implementation` and public `InMemory`. Retain its compile-time canaries.
- **Domain direction:** E-GRAPH generates the allowed area/part DAG from
  `Architecture.scala`, checks the actual configuration edges, and E-PKG restricts
  where declarations live. A lower part cannot name a higher part's implementation;
  its own port remains available to the higher implementer. Retain the build check.
- **Permission declaration:** `Catalogue.Declared`, `Catalogue.declare` and
  `Catalogue.command` require `Op[I, O] & Requires[?]`; `Requires.permission` is final
  and comes from `Permission.Named[P]`. An operation without a permission does not
  typecheck as a registered operation. This proves declaration, not whether the
  permission is the right one or whether the principal matrix is correct.

## Contract suites: upstream representation gap

Test-suite TASTy is visible, including `BookmarkServiceContract`. However, arch4s
0.1.0 merges a trait/class and its companion under one normalized name and keeps
the non-object definition, discarding the companion's members and dependency
edges. Nested classes remain visible. `TastyImportSuite` and its `imports/Port`
fixture reproduce this: `Port.Live` and `Port.InMemory` are imported, but the
companion factory `Port.live` is absent from `Port`'s imported members.

A suite that calls a store or companion factory therefore cannot reliably be traced
through that factory to `Implementation`. Checking test names or mere references
would not prove that the shared contract runs on both twins. The upstream change
needed is a distinct class/object identity (or retained companion members and edges),
including callee member identities for tracing factories. No alternate inspector or
source-name approximation is introduced here. This is an upstream issue draft for
the owner; no issue was posted.

## Repository confinement: owner decision required

The proposed **M-ARCH-REPOSITORY** selects every imported type ending in
`Repository` or `Repo` and rejects a dependent outside the repository's exact feature
package or its subpackages. A compiled `ForeignReader` fixture failed; a same-package
`LocalReader` passed. The application check failed, including these diagnostics:

```text
com.histmersion.domain.catalogue.evidence.PostgresEventLinkRepository uses com.histmersion.domain.catalogue.events.PostgresEventRepository outside com.histmersion.domain.catalogue.events
com.histmersion.domain.catalogue.maptiles.TileRepo uses com.histmersion.domain.catalogue.events.PostgresEventRepository outside com.histmersion.domain.catalogue.events
com.histmersion.domain.media.links.CatalogueLinkAliases uses com.histmersion.domain.catalogue.places.PictureSite.Repository outside com.histmersion.domain.catalogue.places
com.histmersion.domain.media.assets.IdentityStore uses com.histmersion.util.identity.Record.Repository outside com.histmersion.util.identity
com.histmersion.server.histmersionServer.package uses com.histmersion.domain.catalogue.places.PostgresPlaceRepository outside com.histmersion.domain.catalogue.places
```

Locations include `PostgresEventLinkRepository.scala:20`, `TileRepo.scala:18`,
`CatalogueLinkAliases.scala:11`, `IdentityStore.scala:15` and
`histmersionServer.scala:785`. Server composition constructs many other repositories.

Decision: are shared transaction-scoped repository ports such as `Record.Repository`
part of the prohibited API? Strict confinement requires feature-owned ports and
facades, including a decision about identity updates inside a feature transaction.
It also requires moving server repository construction behind feature store factories.
No composition exemption or shared-port allow-list has been added.

## Transaction callers: owner decision required

The proposed **M-ARCH-TRANSACTION** rejects calls to the domain `Transactor` outside
a service trait, its nested implementation or a direct implementation, and outside
the transaction machinery in `util.database`. Its ordinary-class `Runner` canary
failed and its service control passed. These application diagnostics remained:

```text
com.histmersion.util.log.TracedTransactor opens a transaction outside a service (TracedTransactor.scala:14)
com.histmersion.util.log.TracedTransactor opens a transaction outside a service (TracedTransactor.scala:18)
com.histmersion.domain.library.ingest.AcquisitionItems opens a transaction outside a service (AcquisitionItems.scala:14)
```

`TracedTransactor` forwards `read`/`write` and attaches tracing inside the existing
transaction. `AcquisitionItems` implements `Ingest.Queue.Items` and reads the queue
state directly. Decision: how should forwarding decorators be distinguished from
transaction initiators, and should this ingest port delegate to a named service?
The arch4s edge has the target type and origin member, but no callee member or
callback delegation identity. No symbol exemption or service-name rename was used
to make the audit pass.

## Package cycles: owner decision required

The proposed **M-ARCH-CYCLES** uses `Slices.noPackageCycles()` on the complete main
model. Its compiled two-package cycle failed; the one-package control passed.
The application failed with these concrete cycles (prefix `com.histmersion.` omitted):

```text
util.database -> util.database.stored -> util.database
util.identity -> util.identity.stored -> util.identity
util.jobs -> util.jobs.stored -> util.jobs
domain.catalogue.events -> domain.catalogue.events.stored -> domain.catalogue.events
util.log.stored -> util.log -> util.log.stored
domain.media -> domain.media.assets -> domain.media
api.library -> api.library.citations -> api.library
domain.catalogue.periods.stored -> domain.catalogue.periods -> domain.catalogue.periods.stored
util.plugins.guard -> util.plugins -> util.plugins.guard
domain.library.citations -> domain.library -> domain.library.citations
domain.automation.subjects -> domain.automation.stored -> domain.automation.subjects
domain.research.articles -> domain.research.articles.review -> domain.research.articles
domain.library.acquisition.stored -> domain.library.acquisition -> domain.library.acquisition.stored
domain.personal.stored -> domain.personal -> domain.personal.stored
server.views -> server -> server.views
cli.kernel -> cli -> cli.kernel
plugin.testkit -> plugin.testkit.recorded -> plugin.testkit
```

The module DAG and the package graph differ: model and infra declarations share a
feature package, while stored shapes live in its child package. Adapters in the
parent depend on those stored shapes, which depend on the parent's model types.
Decision: retain a strict package graph and reorganize those declarations, or define
a different cycle unit in the design. No package was filtered out of the audit.

## Plugin annotation consistency: scope decision required

Neither `plugin-api` nor `plugin-testkit` currently uses arch4s's `@publicApi` or
`@internal`. The annotation types live in `arch4s-core`. Applying them to production
requires allowing that library outside `architecture` test scope, which this brief
does not permit. Running `PublicApi.noPublicApiDependsOnInternal` on unannotated
types would give no coverage. Decision: authorize the annotation dependency and
classify the SPI/testkit API and internals, or specify another annotation policy.
No vacuous annotation rule is reported as enforced.

## Conversion detector boundary

The enabled **M-ARCH-CONVERSION** checks methods and extensions taking exactly one
case-class parameter and returning a case class in another model, wire or infra/stored
source root. It rejects a recorded instantiation of that returned class unless the
member also has a Chimney dependency. The canary includes explicit domain-to-wire
and domain-to-stored constructors and genuine Chimney transformations as controls.
This detector started with zero application violations. A broader candidate also
flagged service construction, newtype parsing and rendering: a call edge identifies
only the target type, so it cannot establish that a called member is a constructor.

This is deliberately limited to direct product mappings and constructions arch4s records. Its importer skips
synthetic symbols, so synthetic case-class `apply` calls can be absent, and it
deduplicates edges by origin/member/target/kind. It does not expose inline-expansion
provenance. A member mixing Chimney with a hand-written mapping cannot be fully
audited with this model. Wrapped results, collections and sum mappings are outside
this detector. A complete mapping rule needs upstream callee identities
and written/generated provenance; there is no hand-written TASTy walker here.

## Review boundaries

The implemented commits separate dependency admission, compiled inputs, the one
enabled invariant, and this report:

| subject | files |
|---|---|
| Add arch4s to architecture tests with the matching TASTy inspector | `project/enforcement/Versions.scala`, `Libraries.scala`, the architecture dependency row in `Architecture.scala`; `modules/architecture/THIRD-PARTY.md`, `TastyImportSuite.scala` |
| Inspect compiled application and contract TASTy with arch4s | architecture test edges in `Architecture.scala`; architecture input wiring in `PartExtras.scala`; `TastyModel.scala`, `TastyImportSuite.scala`, `canaries/imports/Port.scala`, the Central-resolution evidence in `THIRD-PARTY.md` |
| Enforce detectable direct product mappings through Chimney | `ConversionRule.scala`, `ConversionSuite.scala`, `canaries/conversions/Mapping.scala` |
| Document arch4s coverage and the blocked architecture decisions | `rewrite/enforcement.md`, `rewrite/m0/acceptance.md`, this report |

Scala paths in the last two code rows are relative to
`modules/architecture/src/test/scala/com/histmersion/architecture/`.

The stopped-rule implementation and compiled fixtures were preserved in a local
review patch, outside the active source tree; it passes `git apply --check`. After
the owner's decisions, the proposed separate commits and patch file groups are:

| proposed subject | files in the review patch |
|---|---|
| Confine repositories to feature packages | `RepositoryRule.scala`, `RepositorySuite.scala`, `canaries/repository/owned/{RecordsRepository,LocalReader}.scala`, `canaries/repository/foreign/ForeignReader.scala` |
| Restrict transaction initiation to services | `TransactionRule.scala`, `TransactionSuite.scala`, `canaries/transactions/{CanaryService,Runner}.scala` |
| Reject package dependency cycles | `PackageCyclesSuite.scala`, `canaries/cycles/{first/First,second/Second}.scala` |

These are failing proposals, not commits ready to land. Contract tracing and SPI
annotation checks have no proposed implementation until their representation and
dependency policy are resolved. No stopped check is counted as implemented in M0.

## Validation

All requested checks passed on the implemented tree:

- Root `Test/compile`.
- `architecture/testOnly *`: 9 suites, 19 tests, no ignored tests; the direct-product
  mapping selection is nonempty and has zero violations.
- `enforcement-rules/testOnly *`: 3 suites, 237 tests, no ignored tests.
- `enforcement-canaries/testOnly *`: 4 suites, 153 tests, no ignored tests, together
  with the expected failing verification canaries.
- `bash scripts/enforcement/build-canaries.sh`: all 8 scenarios fail with their
  required diagnostics, so the canary runner succeeds.
- `bash scripts/enforcement/format-check.sh`: the invalid-source canary fails and
  all tracked sources are formatted. The standalone formatter required the installed
  Java 24 runtime because a formatter dependency requires a newer JVM than Java 22.
- `ImportConventions.scala --check` over all 6 changed architecture Scala sources:
  no package/import changes required.
- `git diff --check` and `git apply --check` for the stopped-rule review patch.

The audit failures above were reproduced before stopping those candidates. They
are not test failures hidden in the implemented tree. No live database was used,
no suppression or baseline was added, and nothing was pushed.

The commits contain PGP signatures. Additional local signature verification could
not open GPG's trust database inside the sandbox; the escalation request returned
`approval request failed`. That verification was not part of the build checks.

# Read-only storage inspection and owned cache metadata

Date: 2026-12-11

## Decision

Storage diagnostics inspect a configured root without mounting it. A mount creates
directories and would turn an absent basemap cache into an existing empty directory before
the report could observe it. `util.storage.inspection.Inspector` performs read-only metadata
walks and finds volume information through the nearest existing ancestor, including for
an absent root.

One inspector shares its entry and elapsed-time budgets across the root measurement and
subsequent archive, unfinished-download and cache measurements. It reads file attributes,
never file contents. A cap produces a partial measurement whose byte and file counts are
lower bounds. The inspector does not follow child symlinks during a walk and refuses
explicit keys whose resolved ancestors escape its root. Typed storage problems retain
unexpected filesystem failures.

The data registry keeps each cache inside its owning store contribution. A cache therefore
cannot name a different holding location. Registration rejects duplicate owners, store
locations and cache names, preserving declaration order for successful contributions.
Store descriptions carry the labels, archive and unfinished-download keys, and shrink
advice a report will consume.

The basemap layer owns its archive, work-directory and demanded-cache keys. Acquisition,
removal and the mounted store use these helpers so diagnostics can consume the same
locations rather than reconstructing another set of paths.

## Evidence and remaining work

`InspectorSuite` exercises an absent root without creating it, the original 6,000-byte
archive/unfinished-download/cache scenario, a shared entry budget, a zero time budget and
escaping and cyclic child symlinks. `RegistrySuite` checks ownership, ordering and duplicate
refusals.

These are foundations for the original basemap storage comparison. The actual catalogue
contribution, report consumer and original-record comparison remain required. These types
and tests alone do not establish registry or storage-report parity; S5b remains not met.

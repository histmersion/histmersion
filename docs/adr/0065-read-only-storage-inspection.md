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

The entry point supplies the inspector's clock. Its elapsed-time budget uses that clock;
tests advance it deterministically and never sleep to expire a walk.

Entry and time limits are a node of the live settings graph. Each report reads its current
limits once, so a reload changes the next report without replacing its consumer or changing
an inspection already in progress. A regression reloads the actual node to a zero entry
budget and checks that the same consumer returns a partial lower bound instead of its old
complete size.

The catalogue contributes its four original store descriptions and three basemap cache
descriptions. The composition builds the registry from that contribution. The file-report
adapter consumes the registered archive, unfinished-directory and cache keys, labels and
shrink advice. The basemap producer and report use the same configured root.

One settings-read operation exposes the report through `GET /api/data/storage`, MCP
`data_storage` and CLI `data storage`. Missing roots remain absent; volume information
comes from their nearest existing ancestor. Entries retain their structured metadata and
measurement problems; the wire record retains the original thirteen entry fields.

## Evidence and remaining work

`InspectorSuite` exercises an absent root without creating it, the original 6,000-byte
archive/unfinished-download/cache scenario, a shared entry budget, a zero time budget and
escaping and cyclic child symlinks. `RegistrySuite` checks ownership, ordering and duplicate
refusals.

`BasemapStorageOracleSuite` compares the actual catalogue contribution with the unchanged
original registry, and every field of the original missing-basemap entry with the actual
report. The only original value normalizations are its temporary path and volume identity;
JSON object member order has no meaning. The populated original scenario retains its
6,000 bytes, three files and archive/unfinished-download/cache detail. Further cases check
all three demanded-cache labels, a custom registered cache's label and holding key, and the
shared REST/MCP/CLI catalogue with permission refusal.

This operation currently measures the configured basemap root. The broader About report,
database tables, backups, nested-store accounting and its background measurement cache are
not supplied by this operation. Their existing incomplete status is retained; this evidence
establishes the basemap registry and entry comparison, not whole-report parity.

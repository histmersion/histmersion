# 0079. What a bundle carries, who decides a merge, and how places will merge deterministically

- Status: accepted (decided 2026-10-03 and 2026-10-30; recorded from the retired `docs/research-merge-import.md` and
  `docs/research-deterministic-merge.md`). The deterministic place merge is not built yet (#91).
- Date: 2026-12-23

## Context

Two installations exchange their collections as `.hmx` bundles and merge them with a planner. The owner decided what a
bundle carries and, for a later order-independent merge of places and other reference data, answered eleven of the
twelve questions the design asked.

## Decision

**Calibre is outside the export (2026-10-03).** Calibre is optional. A person may organise originals in it, but once a
source is OCR'd the database holds everything the corpus needs: metadata, body, assets, findings, edges and the
server's own stored copy of the original (by SHA-256). Export and import move database content only. `calibre_id` is a
per-machine pointer, neither exported nor matched on; Calibre identifiers never serve as a matching key. A merged
installation can rebuild a Calibre library from the stored originals with `calibre sync --apply`.

**A person decides scholarly conflicts.** An agent presents a merge plan; it does not resolve it. Status, article and
edition questions always block until a person answers them, and saving a session's resolutions is a person's action.

**Deterministic merge of reference data (2026-10-30)**, questions 1–11 answered as the design recommended:

1. The authority ranks stand as listed; a national register outranks Wikidata for a monument's period and kind.
2. A one-time rename of the ids that rank-then-key changes is accepted, every old id kept as an alias; the number is
   reported before the rename runs.
3. Records that carry strong ids of different schemes join by id only, never by fuzzy matching.
4. The rules live in a versioned, stored profile; a database may override it, and lint warns that its derived state
   then differs from its peers'.
5. OSM (ODbL) is exchanged by reference by default (each side fetches the extract); attributed datasets (CC BY,
   ODC-By) travel with their release rows.
6. Tombstones and edit history are kept forever until a peer registry exists.
7. Concurrent edits: last writer wins and is shown; lint reports the conflict; nothing blocks.
8. A person's same-as may join two Wikidata items; it ranks above the automatic join, and lint reports it.
9. Point-only observations of area kinds are hidden (derived visibility), not dropped; their names stay searchable.
10. Live-API datasets carry the upstream revision id where the API gives one; otherwise the retrieval instant is the
    version.
11. A bundle from a newer rules version is accepted; its derived state is marked stale until the server is upgraded.

Question 12 (sources, findings and articles under the same edit model) stays open. Until it is decided, a person
decides those merges through the merge planner.

## Consequences

- A bundle restores nowhere a Calibre library; the receiving side rebuilds one if it wants one.
- Reference data will converge whatever order bundles arrive in, while scholarly content keeps a person in the loop.

## Code

- `modules/util/data` (bundle export and import, the merge planner, sessions and resolutions)
- `docs/user-guide/how-to/backup-and-bundles.md` (what a bundle carries)
- #91 (the deterministic place merge)

# 0077. The domain map: catalogue, library, research, personal, a generic automation engine and supporting areas

- Status: accepted (decided 2026-10-30 and 2026-10-31; recorded from the retired `docs/research-domain-model.md`)
- Date: 2026-12-23

## Context

The domain-model study of October 2026 measured the code's coupling and proposed where every feature belongs. Most
of its answers were recommendations. The owner decided a few of them, and the rewrite's area table
(`rewrite/design/modules.md` §3) keeps that order. This record holds the owner's decisions; the measurements and the
remaining recommendations are not carried over.

## Decision

- **`catalogue`** is the name of the domain of places, periods and events (2026-10-30). `atlas` and `gazetteer` were
  rejected because they cover places only; `chronotope` was rejected as misleading.
- **No `planning` subdomain.** Goals, the task list and the log belong to automation; the acquisition list belongs to
  the library. Acquisition is not a domain of its own.
- **`personal`** is a domain of its own that knows nothing about its targets.
- **OCR, data management and file access are supporting areas**, not domains.
- **No `platform` subdomain** (2026-10-31): jobs, record identity and plugins are supporting areas; the maintenance
  lock and the lint runner belong to data management; the work-list kernel belongs to the engine.
- **Data management is contributed by each domain and run by one supporting area** (2026-10-31). Each owner declares
  what it carries in a bundle and its merge rules; the bundle, merge, backup and checks machinery knows no kind of
  record by name.
- **Automation is a generic engine fed by the domains.** Agent tools are contributed by the domain that owns the data
  (2026-10-31), "AND each workflow tells which tools it can use": a workflow declares, per role, the tools its agents
  may use, across domains where needed; the engine exposes only those, refuses the rest, and rejects a workflow that
  names an unknown tool when it is registered. The engine keeps the toolbox mechanism.

## Consequences

- A lower area reaches a higher one only through an interface the lower one owns and the higher one implements.
- Adding a kind of record means writing its contribution, not editing the generic data-management code.
- An agent never gets a tool merely because it exists; its workflow must name it.

## Code

- `rewrite/design/modules.md` §3 (the areas and what each may see) and `rewrite/design/agents.md` (tool grants)
- `modules/catalogue`, `modules/library`, `modules/research`, `modules/personal`, `modules/automation`
- `modules/util/data` (data contributions), `modules/util/jobs`, `modules/util/identity`, `modules/util/plugins`,
  `modules/util/ocr`, `modules/util/storage`
- `modules/automation/model/src/main/scala/com/histmersion/domain/automation/workflows/WorkflowDefinition.scala`

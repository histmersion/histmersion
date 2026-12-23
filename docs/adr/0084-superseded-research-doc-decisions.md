# 0084. Superseded decisions of the retired research documents

- Status: accepted (an index; each entry is superseded as stated)
- Date: 2026-12-23

## Context

The research documents under `docs/` (`research-*.md`, `research-domain-model/`, `plan.md`, `design.md`) were removed
on 2026-12-23: the repository's documents are the user guide and the ADRs. The decisions in them that still hold are
ADRs 0076–0083. This record lists the ones that no longer hold, with what replaced each, so a reader of old commits or
issues can tell.

## Decision

| decision (date, retired document) | replaced by |
|---|---|
| The upgraded converter stack (docling 2.142, docling-ibm-models 4) is not adopted, because it OCRs one of three test scans worse (2026-10-24, `research-converter-upgrade.md`) | later converter upgrades; the converter's rules are ADR 0013 |
| `Filter` is a wire record in `api`, and the shared vocabularies live in a `values` module as plain types (2026-10-25, `research-module-layout.md`) | the rewrite's kernel and part layout (`rewrite/design/kernel.md`, `rewrite/design/modules.md`); there is no `values` module |
| The domain takes settings records of its own, converted by the server (`research-module-layout.md`) | kept, restated as recommendation C7 of `rewrite/design/README.md` |
| The module layout of master (`values`, `api`, `config`, `files`, `core`, `db`, `server`) and the domain-model study's slice plan (`research-module-layout.md`, `research-domain-model.md`) | `rewrite/design/modules.md`; the domain decisions that remain are ADR 0077 |
| A `platform` subdomain at the bottom (proposed, `research-domain-model.md` Q20) | dissolved by the owner on 2026-10-31 (ADR 0077) |
| `core` splits into a contract module (DTOs, `Filter`, endpoints, Markdown) and server-only database code (2026-08-25, `plan.md`) | the rewrite's operation registry and per-area `wire`, `model`, `infra` and `surface` parts (`rewrite/design/modules.md`) |
| A review stops on any omission churn (every open MAJOR a missing critique in the run's last pass) (2026-10-15, `research-process-managers.md`) | the converging rule of 2026-10-17 (ADR 0080) |
| The goal focus admits the managers' work, with pins, `max-active-goals` and `focus-ratio` (2026-10-23, `research-process-managers.md`) | the central scheduler, which admits every manager's work by the goals' priorities (2026-10-24) |
| Localhost-only publishing is the protection; binding to every interface is an explicit opt-in, with no authentication layer (2026-08-25, `design.md`) | a resolved principal for every request, reads gated like writes, and no start on a non-loopback bind without authentication (`rewrite/inventory/planned.md` §1, `rewrite/enforcement.md` G69–G71); accounts are ADR 0082 |
| The nine map style presets and Leaflet (`research-map-styles.md` §1–§6) | MapLibre with the *Readable* and *Physical* base maps (ADRs 0043, 0081) |
| Each kind of extension is its own ServiceLoader service (spike A, `research-plugins.md` §2.2 as first written) | one `Plugin` service (ADR 0078) |

Research recommendations that the owner never decided (the measurements, the open questions answered only by their
author, the performance notes and the as-built narratives) are not carried over; the code and its tests are their
record now.

## Consequences

- The removed documents stay in the history until the history rewrite purges them (#52); none of them is cited as a
  source of a rule any more.

## Code

- None of its own: each replacement names its code.

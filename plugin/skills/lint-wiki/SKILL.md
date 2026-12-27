---
name: lint-wiki
description: Run health checks over the corpus — dangling citation edges, un-enriched sources, missing periods/regions/findings, empty summaries, duplicate DOIs, orphans, undated or unlocated findings — plus the judgement checks (contradictions, outdated statuses, missing articles). Use to clean up data integrity and surface follow-up questions after a batch of ingestion.
allowed-tools: Bash(histmersion:*), mcp__histmersion__*
---

# Lint the corpus

There is nothing to grep any more: the checks are server-side rules over the database. `wiki/` on
disk is an export mirror and is never the thing being linted.

## 1. Mechanical rules

```bash
histmersion lint                                    # every rule, grouped Markdown report
histmersion lint --rule no-findings --rule no-period --rule no-regions
histmersion lint fix                                # apply the SAFE repairs, then report
```

`mcp__histmersion__lint` with `rules: [...]` and/or `fix: true`.

The source rules include: `dangling-edges`, `unresolved-short-citekeys`, `no-findings`, `no-period`, `no-regions`,
`empty-summary`, `unassessed-status`, `duplicate-doi`, `duplicate-sha256`, `orphan-sources`,
`stale-chunks`, `undated-findings`, `unlocated-findings`; the report lists every rule it ran.

`lint fix` only applies repairs that need no judgement — among them resolving unambiguous short
citekey edge targets and rebuilding missing full-text chunks. Everything else needs judgement, below.

## 2. Judgement checks

Read across the flagged material and look for what a rule cannot see:

- **Contradictions.** Two sources making incompatible claims about the same region and period.
  `histmersion geo when --place "<region>" --from <a> --to <b>` (`mcp__histmersion__geo_when`) puts the
  findings side by side; `histmersion histogram --by region,time --depth 2` shows where they pile up.
  Surface the conflict explicitly — in the sources' `notes` and in the article that covers it —
  rather than silently picking a winner.
- **Outdated statuses.** `histmersion search --status current --limit 200`, then **find-followups** on the
  load-bearing ones; anything with a `refutes`/`supersedes` edge pointing at it
  (`histmersion neighbors <citekey>`) but still `status: current` is wrong.
- **Missing enrichment.** Sources the rules flagged: read them (`histmersion get <ck> --fullText true`) and patch
  in `topics/regions/period/findings` (`mcp__histmersion__patch_source`). Findings with a named place but
  no point that the gazetteer now knows are listed by `finding-unplaced`, and
  `histmersion lint fix --rule finding-unplaced` gives them the geocoder's point. For a name it still
  does not know, find the place under another name (`histmersion places search --q "<name>"`) and add
  the name to it (`histmersion places name add <id> --body '{"name":"<name>","lang":"en"}'`,
  `mcp__histmersion__place_name_add`) — it survives every re-seed; add a place (`histmersion places add`) only
  with a source for its point.
  `finding-placeholder` lists findings whose point only stands for an area (a grid square's centre,
  a region's representative point) and whose place name the gazetteer cannot resolve: give the
  finding a name it knows (or the place that name), or a real point.
- **Gazetteer decisions.** `place-kind` lists places whose sources disagree about what they are. Decide
  from the evidence it prints and record it with `histmersion places set <id> --body '{"kind":"…",
  "periodStart":…,"periodEnd":…,"reason":"…"}'`, `histmersion places merge <id> --body
  '{"into":"<into>","reason":"…"}'` or `histmersion places rm <id> --body '{"reason":"…"}'`
  (`mcp__histmersion__place_override`, `mcp__histmersion__place_merge`, `mcp__histmersion__place_remove`) — every re-seed keeps the decision, and the lint stops listing the place.
- **Orphan articles and missing MOCs.** `histmersion article list` and `histmersion article get <slug>` show
  backlinks and cited sources; a cluster of sources sharing tags but with no article
  (`histmersion facets --field tags` against `histmersion article list --tag <tag>`) is a new-article candidate.
  Propose it, do not invent it silently.

## 3. Fix, queue, report

- Safe fixes: `histmersion lint fix`, `mcp__histmersion__patch_source`, `mcp__histmersion__patch_article`
  (with `append`) — never `put_source` / `put_article` on something that already exists.
- Anything needing the user's call, or an acquisition: `histmersion queue add tasks --text "…"` /
  `histmersion acquire add --body '{"text":"…"}'`.
- Then re-run `histmersion lint` and give the user a short report: what was fixed, what needs their call,
  and the follow-up questions the lint surfaced.
- Log it: `histmersion queue add log --text "lint sweep: N rules clean, M sources enriched, K queued"`.

## Done means

`histmersion lint` returns nothing you have not either fixed or queued with a reason.

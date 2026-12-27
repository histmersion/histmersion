---
name: update-topic
description: Refresh an existing topic by fetching only the DELTA — papers published since the topic was last expanded, plus newly-retracted or superseded sources — and fold them into the corpus and its articles. Use when the user says "update what we know about X", "anything new on X?", or to keep a topic current on a schedule.
allowed-tools: Bash(histmersion:*), mcp__histmersion__*, Agent
---

# Update a topic — fetch the delta, not the topic

## 1. Find the watermark

How current is the topic already?

```bash
histmersion query "select max(year) as newest, count(*) as n from sources where '<topic_slug>' = any(topics)"
histmersion search --topic <topic_slug> --sort year --limit 10
```

(`mcp__histmersion__query` with `body: {sql}`, `mcp__histmersion__search`.) `histmersion facets --field topics --prefix <stem>` lists the
topic vocabulary if you are unsure of the slug — a filter with an unknown topic returns nothing.

## 2. Pull only what is new

```bash
# new literature since the watermark, already deduped against the corpus
histmersion discover search --q "<topic query>" --since <watermark> --notInDb true --limit 25
histmersion discover search --q "<topic query>" --since <watermark> --notInDb true --sort cited --limit 25

# integrity delta
histmersion assess update-retractions        # background; `histmersion assess retractions` shows when it finished
```

(`mcp__histmersion__discover` with `since` + `notInDb: true`; `mcp__histmersion__update_retractions`.)

Then the **forward** delta: run the **find-followups** skill with `since: <watermark>` on the
topic's foundational sources —

```bash
histmersion search --topic <topic_slug> --status foundational --limit 20
histmersion followups --body '{"id":"<citekey>","since":<watermark>}'
```

and re-assess the topic's existing sources for newly-flagged retractions/corrections
(`histmersion assess --body '{"id":"<citekey>","apply":true}'`).

`--notInDb true` and `--since` are the whole point: do not re-read the topic, only the delta.

## 3. Incorporate

- Queue the genuinely new and relevant DOIs:
  `histmersion queue add tasks --text "10.x/y — <paper>, new since <year>" --topic "Update: <topic_slug>"`.
- Ingest and enrich each (**ingest-paper** skill): `histmersion ingest --body '{"id":"<doi>","legalOnly":true}'`
  → `patch_source` → `refs` with `apply: true` → `assess` with `apply: true`.
- Downgrade anything now superseded or debunked: `histmersion patch <citekey> --body
  '{"metadata":{"status":"superseded"}}'` plus a `supersedes` edge from the newer source (see **find-followups**).

## 4. See what moved, then update the article

Before rewriting anything, look at the shape of the evidence:

```bash
histmersion histogram --topic <topic_slug> --by time,region --depth 2 --samples 3
histmersion histogram --topic <topic_slug>
histmersion facets --field tags --topic <topic_slug>
```

(`mcp__histmersion__histogram` with `by: "time,region"` for the tree, without it for the bars,
`mcp__histmersion__facets`.)

Then extend the topic's article — read it first, and **append**, never re-upload:

```bash
histmersion article list --kind concept --q "<topic>"
histmersion article get <slug>
```

`mcp__histmersion__patch_article { slug, body: { append: "## What changed since <year>\n\n…" } }`.
Every paragraph cites a `[[citekey]]`; name the years; state the disagreement rather than smoothing
it. Follow `docs/writing-guide.md`.

## 5. Report the delta

Tell the user what is genuinely new, what shifted the consensus, and what got
retracted/superseded — **not** a re-summary of the whole topic. Then log it:

```bash
histmersion queue add log --text "update-topic <topic_slug>: N new sources, M superseded, retraction sweep clean"
```

## Autonomy

The user can schedule this with **loop**/**schedule**, e.g. a weekly pass over the active topics in
Histmersion's goals (`histmersion goals list`; the active ones are `seeding`/`compiled`) that only
surfaces non-empty deltas. After a pass, add a dated line to the goal's notes (`patch_goal`) and link
any new article or queue item to it (`goal_links`).

The server can also watch a goal by itself: its **watcher** manager `watch:<goal>` (`histmersion agent
manager new --kind watch --goal <slug>`, `mcp__histmersion__manager_create`, or the goal schedules) runs an acquisition
sweep and a currency check on its cron (weekly by default). It is created paused — only a person resumes
it — and it ingests legal open-access finds only when a person turned that on; otherwise its finds land on
the `acquire` list like this skill's. Read what it found with `histmersion agent manager events
watch:<slug>` (`mcp__histmersion__manager_events`) before repeating the same searches here.

## Done means

The delta is ingested and enriched, statuses reflect the new evidence, the topic's article has a
dated section describing what changed, **`/review-article <slug> --fix` on every article touched
returned no MAJOR finding**, and the log entry exists.

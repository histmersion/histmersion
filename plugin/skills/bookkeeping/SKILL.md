---
name: bookkeeping
description: Where project bookkeeping goes — the three Histmersion queues (acquire / tasks / log) reached with `histmersion queue` and `histmersion acquire`, and the rule that compiled content lives in articles. Use whenever you would otherwise create a queue/tracker/changelog file, when recording what to acquire or what to do next, or when logging completed work.
allowed-tools: Bash(histmersion:*), mcp__histmersion__*
---

# Bookkeeping — three queues in the database, no scatter

Bookkeeping lives in **three lists in Histmersion**, reached only through `histmersion queue` and
`histmersion acquire` (CLI) or `mcp__histmersion__queue_list`, `mcp__histmersion__queue_add`, `mcp__histmersion__queue_patch`,
`mcp__histmersion__queue_delete` and `mcp__histmersion__acquire_add`. `meta/ACQUIRE.md`, `meta/TASKS.md` and `meta/LOG.md`
still exist on disk, but they are **exports** written by `histmersion export` — read them in Obsidian, never
edit them. An edit there is overwritten by the next export and never reaches the database. The same exports
write `meta/GOALS.md`, the research goals with their links — read-only too.

| list | whose | holds |
|---|---|---|
| `acquire` | **the user** | what to buy/borrow/download → Calibre: in-copyright or unfetchable works. |
| `tasks` | **the agent** | the backlog: ingestion queues, OA leads to fetch, enrichment/compile follow-ups, currency checkpoints, maintenance. |
| `log` | shared | the dated worklog — one line per meaningful piece of work. |

Never create a fourth tracker: no `queue_*.md`, no `*_watch.md`, no `books_to_acquire`, no
`sources_to_provide`, no scratch checklist in an article. Fold it into one of the three.

## Commands

```bash
histmersion acquire list                  # open items with their ids
histmersion queue list tasks --all true   # include done items
histmersion queue list log

histmersion queue add tasks --text "Ingest 10.1073/pnas.2108537118 — Yamnaya dairying" --topic "Queue: proto_indo_european"
histmersion acquire add --body '{"text":"Burkert, *Greek Religion* — buy/borrow → Calibre","topic":"aegean_religion"}'
histmersion acquire add --body '{"text":"Kristiansen, *The Rise of Bronze Age Society* (Brill 2021; 10.1163/9789004441385)"}'
histmersion queue add log --text "ingested 6 sources for bronze_age_collapse; 2 superseded"

histmersion queue done <id> --status done       # close an item
histmersion queue done <id> --text "<text>"     # rewrite an item's text (keep one item per subject)
histmersion queue rm <id>                       # delete one added by mistake
```

**Imports close their acquisition items.** An ingest/import job that names its item
(`--acquireItem <id>` on `histmersion ingest file <file>`, `--acquire-item <id>` on `histmersion library import
calibre`, `acquireItem` in the body of `mcp__histmersion__ingest` and `mcp__histmersion__collection_import`) ticks it off as `ingested as [[citekey]]` when it succeeds. One that names none
ticks off every open acquisition item whose text contains the source's DOI, and only *proposes* the
items with a similar title (`possible acquisition item #N …` in the job's progress, `histmersion jobs
show <id>`) — close those with `histmersion queue done <id> --status done` once you have checked they are
the same work. Write the DOI into an acquisition item whenever you know it: it is what lets the import close it.

`mcp__histmersion__queue_list` takes `list` and `all`; `mcp__histmersion__queue_add` takes `list` and `body: {text, topic}`;
`mcp__histmersion__queue_patch` takes `id` and `body: {status, text, topic, reason}` (`status: "done"` closes it);
`mcp__histmersion__acquire_add` takes `body: {text, topic}`. `topic` groups items under a heading; on `log` it
defaults to today's date, so an added line lands in today's entry. An add names who adds the item, as
`createdBy` in the body: `plugin` and `workflow`, and your `agentDefinition`, `provider` and `model`
(all three, or none). On the command line the same identity comes from the `HISTMERSION_AGENT_*`
variables your environment sets.

## Routing rule (decide in one step)

- "The user must obtain X" → `histmersion acquire add`.
- "I should fetch / ingest / enrich / check X" → `histmersion queue add tasks`.
- "We just did X" → `histmersion queue add log`.
- "This is a finished synthesis" → it is content → an **article**
  (`mcp__histmersion__put_article` / `patch_article`), not a queue.

## Refreshing the markdown mirror

```bash
histmersion export wiki --no-meta          # sources → wiki/sources/<citekey>.md, articles → wiki/<kind>/<slug>.md
histmersion export wiki --meta-dir meta    # … and meta/ACQUIRE.md · TASKS.md · LOG.md · GOALS.md
```

Run these after a batch of work so Obsidian and git history see the current state. Until you do, the
files on disk are **stale** — say so if the user is reading them. `histmersion queue import <dir>` is the
reverse and is a recovery tool, not part of the normal loop; it reads the three queue files only —
`GOALS.md` is export-only (goals are changed with `histmersion goals …`).

## Conventions

- Items are plain text: reference articles by slug (`bronze_age_collapse`) and sources by citekey.
  `[[wikilinks]]` belong in article bodies, not in queue items.
- Keep them current as you work: close items the moment they are done; a stale open item is worse
  than no item.
- "What do I need to get?" → `histmersion acquire list`. "What's left?" → `histmersion queue list tasks`.
  "What did we do?" → `histmersion queue list log`. One predictable answer each.

## Done means

The work is represented in exactly one of the three lists, nothing was written to a new markdown
tracker, and any finished item is closed with `histmersion queue done <id> --status done`.

---
name: histmersion-query
description: Answer a research question against the Histmersion corpus with the MCP tools or the histmersion CLI (search → facets → get_source → neighbors → followups), citing citekeys. Use whenever a question touches comparative mythology, folklore, Bronze-Age history or Indo-European origins/migrations — instead of grepping markdown files or answering from memory.
---

# Querying Histmersion

Histmersion holds the OCR'd scholarly corpus in Postgres/PostGIS: 209 sources with geo-located,
deep-time-scoped **findings**, a ~55,000-place **gazetteer**, 38 compiled **articles**, and typed
citation **edges**. **Never grep the markdown corpus and never answer from memory** — the point of
the database is that place, period, status and provenance are structured data.

Two surfaces over the same handlers, same Markdown output:

| surface | use it when |
|---|---|
| **MCP tools** `mcp__histmersion__*` | you are an agent with the plugin/MCP server configured — the default |
| **CLI** `histmersion …` | in a shell, a script, or when MCP is unavailable |

MCP needs a key, on the server's own computer too. `.mcp.json` sends the assistant key, `mcp.key` beside the
user's settings file (`~/.config/histmersion/mcp.key`), as `Authorization: Bearer <key>`; `just mcp-json` in the
Histmersion repo writes it there. That key may do everything the owner may except change the administrative
settings. Without it only `version`, `health` and `session` answer, and every other tool is refused with
`KeyRequired`: regenerate `.mcp.json` and restart the session. The CLI reads the owner's key itself.

Server down? Restart its service (macOS: `launchctl kickstart -k gui/$(id -u)/com.histmersion.server`; Linux:
`systemctl --user restart histmersion`), then `histmersion health` / MCP `health`.

Deep time is a **signed integer year**: 3300 BCE → `-3300`, 1200 BCE → `-1200`, 1500 CE → `1500`.
No dates, no eras, no strings.

## The read tools (these are the ones for answering questions)

| MCP tool | CLI | returns | when to use |
|---|---|---|---|
| `health` | `histmersion health` | server + schema version | first call when anything looks wrong |
| `search` | `histmersion search --q "<q>"` | matching sources, each with the findings that matched and why | **the entry point.** `verbose: false` for compact listing |
| `facets` | `histmersion facets --field <field>` | the vocabulary of `tags`\|`authors`\|`places`\|`topics`\|`status` inside the current filter, with distinct-source counts | **before guessing a tag** — an unknown tag returns nothing |
| `get_source` | `histmersion get <ck> [--section toc\|body\|findings\|notes\|all] [--heading "…"] [--offset N --chars M]` | metadata, summary, findings, optionally a body section/slice | after search, to read what a source says; use `section` to avoid loading the whole body |
| `neighbors` | `histmersion neighbors <ck> [--kind challenges]` | typed edges to/from a source, split into Sources and Topics | before relying on a claim |
| `contradictions` | `histmersion contradictions [--citekey ck] [--since YEAR]` | disagreement edges (challenges/refutes/updates/superseded_by) and contested statuses | "what is disputed?" — focused view of the sparse disagreement graph |
| `geo_when` | `histmersion geo when …` | individual findings by place / bbox / deep time | "what happened *here*, *then*" |
| `histogram` | `histmersion histogram …` | sources per adaptive time bucket, table + bars; with `by` a nested tree of counts | "when is the evidence" |
| `places` / `place` | `histmersion places search --q …` \| `places show <id>` \| `places children <id>` | the gazetteer: a name → a place **id**, and what it contains | **before filtering by a region** |
| `list_articles` / `get_article` | `histmersion article list\|get` | the compiled wiki | before compiling anything — the topic may already have an article |
| `followups` | `histmersion followups --body '{"id":"<ck>","since":Y}'` | citing papers with intents and a proposed edge kind | "has this been challenged?" — a **live network call** |
| `assess` | `histmersion assess --body '{"id":"<ck>"}'` | retraction / correction / impact verdict | before citing anything unchecked |
| `discover` / `work_meta` / `wikirefs` | `histmersion discover search\|meta\|wikirefs` | literature we do **not** have | filling a gap the corpus cannot answer |
| `query` | `histmersion query "<SQL>"` | one read-only SQL statement | questions the other tools cannot express |
| `lint` | `histmersion lint` | the corpus-integrity rules | after ingestion, or to explain odd edges |
| `queue_list` / `acquire_list` | `histmersion queue list <list>` / `acquire list` | the acquire / tasks / log bookkeeping | recording a gap instead of writing a file |
| `merges` | `histmersion merge list\|show\|ledger` | merges from other collections; one merge's report; a record's ledger (which record over there it came from) | "where did this source come from?" after a merge |

Write tools (`put_source`, `patch_source`, `put_article`, `patch_article`, `ingest_doi`,
`archive_import`, `refs`, `backup`, …) all exist too — see **`histmersion-ingest`** and **`histmersion-compile`**.
The live `tools/list` is the truth.

## Parameter names: MCP vs CLI

All filter-based tools (`search`, `facets`, `geo_when`, `histogram`, `list_articles`) take the same
filter, under the same names on MCP and the CLI.

| concept | MCP (all filter tools) | CLI (all of them) |
|---|---|---|
| words | `q` | `--q` |
| deep-time window | `from`, `to` | `--from`, `--to` |
| publication years | `yearFrom`, `yearTo` | `--yearFrom`, `--yearTo` |
| place | `place: [id]` | `--place <id>` (repeat it) |
| tags / topics / status / authors | `tag`, `topic`, `status`, `author` | `--tag`, `--topic`, `--status`, `--author` (repeat each) |
| bbox | `minLon/minLat/maxLon/maxLat` | `--minLon --minLat --maxLon --maxLat` |
| sort | `sort` | `--sort` |
| paging | `limit`, `offset` | `--limit`, `--offset` |

A write tool takes its request under `body` (`patch_source {citekey, body:{…}}`). Unknown JSON keys on
MCP inputs are **rejected** with a message listing the accepted keys.

## The loop

1. **`facets` first** to learn the vocabulary — `field: "topics"` or `"tags"` — then `search`.
2. **State the filter and its total** (`search {…} → N`). N > 40: narrow with `facets`, state both.
3. **Read the sources.** `get_source` per hit — summary + findings, not `fullText` (see below).
4. **Hunt disagreement** in the order `docs/writing-guide.md` rule 2 fixes: status search →
   `neighbors` → `followups` with `since` on the foundational ones → the papers' own wording.
5. **Answer with citations**, every paragraph, per `docs/writing-guide.md`.

## How to read a source body without flooding the context

Bodies are **large**: 209 sources, mean 450 KB, **max 5.7 MB** (`beekes2010_etymological`), and 55
sources are over 500 KB. One `fullText: true` call can flood a whole context window.

- **Default: don't.** The `summary` plus the `findings` list is what enrichment produced *for* this
  purpose, and it is what `get_source` returns by default.
- **Use `section`** to fetch only what you need:
  - `section: "toc"` — the table of contents: headings with byte offsets into the body
  - `section: "findings"` or `section: "notes"` — just the structured evidence or the agent's article
  - `section: "body"` with `heading: "Introduction"` — only the body under that heading
  - `section: "body"` with `offset: 0, chars: 4000` — the first 4 000 chars (a trailing hint says how to page)
- Need a specific passage? `search {q:"<exact phrase>"}` — hits carry a `>` snippet of the matching
  passage with its heading, which is usually the sentence you wanted.
- Need what ONE source says about a term? `mcp__histmersion__passages { citekey, q }` (`histmersion passages
  <ck> --q "<words>"`) is `get --fullText true | grep` in one call: the passages around each match, with the
  heading and the `offset` that `section: "body"` reads on from.
- Need numbers? They are in the findings (`_@ eurasian_steppe (47.0, 40.0) · 6500 BCE–3500 BCE_`).
- Only reach for `fullText: true` (= `section: "body"` without offset, capped by the server's
  configured body limit) on a **short** source when a claim genuinely turns on the exact wording.

## Recipe A — a topic question, with its disagreements

> "How settled is the steppe homeland for Proto-Indo-European?"

```
facets  {field:"topics", prefix:"steppe"}     → steppe_hypothesis (16), steppe_ancestry (9)
search  {topic:["steppe_hypothesis"]}         → 16 sources
facets  {field:"status", topic:["steppe_hypothesis"]}
```

```
### status (3)

- foundational (6)
- contested (5)
- current (5)
```

Five contested sources in sixteen: the disagreement is where the answer is. Pull them and walk the
edges:

```
search    {topic:["steppe_hypothesis"], status:["contested"]}
neighbors {citekey:"heggarty2023_language"}
```

```
### References · heggarty2023_language

**Outgoing (this → other)**
- _references_ → **anatolian_hypothesis**
- _references_ → **steppe_hypothesis**

**Incoming (other → this)**
- _challenges_ → [[iecor2025_dataset]] — The Indo-European Cognate Relationships dataset
- _challenges_ → [[phylo2026_validity]] — Testing the validity and adequacy of linguistic phylogenetic analyses
- _refutes_ → [[kassian2025_critique]] — Do 'language trees with sampled ancestors' really support a 'hybrid model'…
```

Note the shape: the **outgoing** `references` edges point at topic slugs and mean nothing; the
**incoming** `challenges`/`refutes` edges point at citekeys and are the answer. Finish with
`get_source` on each side, then write it up per `docs/writing-guide.md`.

## Recipe B — a place and a period, with citations

> "What do we have on Ugarit in the last century of the Late Bronze Age?"

Resolve the name to a gazetteer **id** first. A bare name only matches region **text**; an id
matches the place's polygon **and everything nested under it** — and the difference is real:
`search {place:["anatolia"]}` (the id) returns **115** sources, `place:["Anatolia"]` (the name)
returns **94**, and `place:["Anatolian"]` returns none. The filter takes both without saying which
path it took, so resolve the id and use it.

```
places {q:"Ugarit"}
```

```
### 1 place(s)

- **Ugarit** — `ugarit_lba`
  _polity · 1450 BCE–1190 BCE · 16 finding(s) · traced by hand after Bryce, The Routledge Handbook…_
```

```
search {place:["ugarit_lba"], from:-1250, to:-1150}   → 12 sources
```

Each hit lists the findings that matched, with why — `place: ugarit_lba` marks a spatial match,
`period` a temporal one:

```
- **kaniewski2011_peoples** — The Sea Peoples, from Cuneiform Tablets to Carbon Dating
  _2011 · current · Northern Levant, Syria, Ugarit, … · 1215 BCE–1190 BCE_
  matches:
    - Radiocarbon dating of the destruction layer (Level 7A) at Gibala-Tell Tweini … establishes
      1192-1190 BC as the absolute date of the Sea Peoples' terminal destruction…
      _Northern Levant, Syria (35.3717, 35.9368) · 1192 BCE–1190 BCE · period, place: ugarit_lba_
```

Those dates and coordinates are the citable numbers — do not re-derive them. For the shape of the
evidence before reading it: `histogram {place:["anatolia"], from:-2000, to:-1000}`, or
`histogram {…, by:"time,region", depth:2}` for a nested tree. Both count **non-additively** — a
source lands in every bucket its period overlaps — so children never sum to their parent.

## Recipe C — "what has been challenged since YEAR"

Three steps, cheapest first.

**1. Use `contradictions` for a focused view.**

```
contradictions {since: 2023}
```

This returns every source with a `challenges`/`refutes`/`updates`/`superseded_by` edge AND every
source whose status is contested/superseded/debunked/retracted, filtered by the challenging source's
year. For one source:

```
contradictions {citekey: "heggarty2023_language"}
```

**2. Or search by status** for the broader set:

```
search {status:["contested","superseded","debunked"], yearFrom:2023, verbose:false}   → compact list
```

**3. Prefer the stored edges.** `neighbors` (now split into **Sources** and **Topics** sections) is
a database read — instant, offline, and already curated. But it is **sparse**: across all 209 sources
there are only a handful of source-to-source disagreement edges. Empty `neighbors` output is *not*
evidence that nothing challenged the paper — `contradictions` and `followups` are the answer.

**3. Only then `followups`** — a live Semantic Scholar call, seconds per source, and it reaches work
that is not in the corpus at all:

```
followups {body:{id:"gray2003_language", since:2015, limit:10}}
```

```
| ★ | title | year | intents | proposed edge | in corpus |
| --- | --- | --- | --- | --- | --- |
|  | Testing the validity and adequacy of linguistic phylogenetic analyses | 2026 |  | **cites** | `phylo2026_validity` |
|  | Applying invasion criterion to cultural evolution. | 2026 |  | **cites** | — |
…
_Re-run with `apply: true` to record these as typed edges (only papers already in the corpus get one)._
```

Run it on the **foundational** sources only (`search {topic:[…], status:["foundational"]}`), not on
all N. Two cautions on the output:

- The **proposed** edge kinds are `confirms|challenges|refutes|supersedes|cites` — a *different*
  vocabulary from the kinds actually stored (`references, challenges, refutes, updates,
  superseded_by`). `cites` and `confirms` and `supersedes` are not storable kinds. Never write
  `cites` or `supersedes` in prose; the code stream is reconciling the two lists.
- Rows with `in corpus: —` are acquisition candidates, not evidence. Record them:
  `acquire_add {body:{text:"<title> — critique of <ck>"}}`.

## The work lists — MCP and CLI

Same three lists (`acquire` = what the **user** must obtain · `tasks` = the agent's backlog ·
`log` = the dated worklog).

| | CLI | MCP |
|---|---|---|
| read | `histmersion queue list tasks [--all true]` · `histmersion acquire list` | `queue_list {list:"tasks", all:true}` · `acquire_list {}` |
| add | `histmersion queue add tasks --text "<text>" --topic "<t>"` · `histmersion acquire add --body '{"text":"…"}'` | `queue_add {list:"tasks", body:{text:"…", topic:"…"}}` · `acquire_add {body:{text:"…"}}` |
| done | `histmersion queue done <id> --status done` | `queue_patch {id:<n>, body:{status:"done"}}` |
| rewrite | `histmersion queue done <id> --text "<text>"` | `queue_patch {id:<n>, body:{text:"…"}}` |
| remove | `histmersion queue rm <id>` | `queue_delete {id:<n>}` |
| export | `histmersion export <dir>` (writes `meta/`) | — |

`queue done` changes any part of an item (status, text, topic, reason): give `--status done` to close it.

## Rules

- **Cite everything.** `[[citekey]]`, the full stored key. `cline2014_year`, not `cline2014`.
- **Never invent a citekey.** `get_source` refusing an unknown citekey means it is not there.
- **Never infer geography or dates.** Coordinates and periods come from findings.
- **Report the gaps** under *Unresolved*, and `acquire_add` what would fill them.
- **Edges join stored sources.** `neighbors` marks an edge to a work not in the corpus yet as
  *unresolved* (and one naming a compiled article as an article); `lint {rules:["dangling-edges"]}`
  lists the unresolved ones — each is a candidate to acquire.
- **Prefer the web UI for shape questions.** `open $HISTMERSION_PUBLIC_URL` gives the map × timeline view;
  a link to it is often a better answer than a paragraph.

Writing the answer up: **[`docs/writing-guide.md`](../../docs/writing-guide.md)** and the
**`histmersion-compile`** skill. Adding sources: **`histmersion-ingest`**. Keeping statuses honest:
**`histmersion-currency`**.

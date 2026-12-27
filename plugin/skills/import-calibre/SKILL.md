---
name: import-calibre
description: Import a purchased book or paper from the local Calibre library into the research corpus. Use when a needed foundational work (especially the books the OA pipeline can't fetch — Anthony, West, Dumézil, Burkert, Cline, Eliade…) is in the user's Calibre library. Histmersion copies the file out; the Calibre original is never touched.
allowed-tools: Bash(histmersion:*), mcp__histmersion__*
---

# Import from the Calibre library

Calibre holds the **originals** and is canonical. `histmersion library … calibre` is the only way this
workspace touches it — never run `calibredb` (or any other Calibre command) directly, and never a Calibre
*write* command against the library.

`histmersion library <verb> calibre` asks the server's Calibre collection, which reads the library on
the machine Calibre lives on and stores the file through the normal ingest path
(`histmersion library calibre <verb>` runs the same collection on the CLI's own host instead).

## 1. Find the book (read-only)

```bash
histmersion library search calibre --q "<title / author / topic>" --limit 20
```

Returns matching `id`, title, authors, year and available formats. To find the books the user added
to Calibre that are not in the corpus yet, list the entries no source links, newest first, with their
file paths:

```bash
histmersion library search calibre --unlinked true [--limit 20] [--q "<narrowing query>"]
```

PDF and EPUB import directly;
**KFX/MOBI are DRM/Kindle formats** and must be converted to EPUB or PDF in the Calibre GUI first
(that adds a new format to the same book — then search again).

## 2. Import

```bash
histmersion library import calibre --body '{"id":"<calibre-id>","citekey":"<key>","format":"pdf|epub","convert":true}'   # citekey, format optional; "convert":false skips the OCR
```

The file is copied out, OCR'd (figures kept) and stored as a source with `provenance: calibre` and
its `calibreId`, so the original can always be identified. The library itself is untouched. Follow
the OCR job with `histmersion jobs show <id>` (`mcp__histmersion__job`).

MCP: `mcp__histmersion__collection_search`, `mcp__histmersion__collection_import`, `mcp__histmersion__collection_push` and the other
`collection_*` tools with `name: "calibre"` (writes take their request under `body`), the same operations
as `histmersion library … calibre`.

## 3. Enrich

**First check whether the server already queued it.** With embedded agents on and
`agents.auto-enrich` on (the default once agents are on), the import job itself queues an
`enrich-source` run for a new source: its progress line (`histmersion jobs show <job id>`,
`mcp__histmersion__job`) reads `enrichment queued: run <id>`. Since the process managers' phase 2 it usually reads `enrichment queued: item #<n> of the enrich manager` instead:
the `enrich` manager runs it (`histmersion agent manager items enrich`, `mcp__histmersion__manager` with `id: "enrich"`); while that
line also says `paused`, nothing runs until a person resumes the manager — enrich by hand meanwhile, or ask.
Follow a run with
`histmersion agent show <id>` (`mcp__histmersion__run_status`) and review what it wrote instead of enriching
in parallel. With no such line (agents off), or `enrichment not queued: <why>` (no model can run, the
source already had findings or notes), enrich by hand as below.

As in **ingest-paper**: `histmersion get <citekey> --fullText true` to read, then `mcp__histmersion__patch_source` for
`summary / topics / regions / period / tags / findings / notes / metadata.status`. Signed years, BCE
negative; findings carry lat/lon. For a 500-page book, focus on the thesis and the load-bearing
claims — an exhaustive pass is not the goal.

## 4. Close the acquisition item

Importing from Calibre satisfies an acquire-queue entry, and the conversion job closes it on success
(`ingested as [[citekey]]`):

- `histmersion library import calibre --id <calibre-id> --citekey <key> --acquire-item <id>` (or `"acquireItem"` in
  the body) names it — the job ticks exactly that one off (not with `"convert":false`, which runs no job);
- without it, the job ticks off every open item whose text names the book's **DOI**, and lists items
  with a similar title as `possible acquisition item #N (similarity 0.83): …` in its output. Those
  are never closed for you — a preprint and its published version, or an article and the author's
  later book, look alike. Check each one, then close it by hand if it is this work:

```bash
histmersion acquire list
histmersion queue done <id> --status done
```

## Do NOT push it back

A `provenance: calibre` source is already in the canonical store. `histmersion library gaps calibre` skips it.
Running `histmersion library push calibre` on it would duplicate the book.

## Done means

`histmersion get <citekey>` shows the OCR'd body plus real enrichment, the acquire item is closed, and
`histmersion library gaps calibre` does not list the citekey.

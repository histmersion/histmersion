---
name: import-archive
description: Acquire a book from the Internet Archive (archive.org) into the corpus. Use for out-of-print / older scholarly books the OA pipeline can't fetch (Nilsson, Burkert, Watkins, Anthony, Gimbutas, Dumézil, etc.). Imports only PUBLICLY-available items; lending-only scans are detected and refused (no DRM circumvention).
allowed-tools: Bash(histmersion:*), mcp__histmersion__*
---

# Import from the Internet Archive

Histmersion fetches only **public** archive.org items. A lending-library item is reported and refused —
borrowing it on the archive.org website is the only legitimate way to read it, and nothing here
circumvents that.

## 1. Find it and check availability

```bash
histmersion archive search --q "<title> <author>" --rows 10
histmersion archive info --id <identifier>
```

`mcp__histmersion__archive_search` with `q`, or `mcp__histmersion__archive_info` with `id` (one item's files + lending restriction).

Verify the matched title is actually the book — distinctive titles match reliably, generic ones
mis-hit. Prefer an item carrying an **EPUB** or a text-layer PDF over a raw image scan.

## 2. Import

```bash
histmersion archive import --body '{"id":"<identifier>","citekey":"<key>","format":"epub|pdf"}'   # citekey, format optional
```

`mcp__histmersion__archive_import` with `body: {id}` (+ `citekey`, `format`).

The server downloads the public file, runs the same OCR job as any ingest (keeping figures), and
creates the source with `provenance: archive_org`. Follow the job with `histmersion jobs show <id>`
(`mcp__histmersion__job`).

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

Same as **ingest-paper**, section-aware for a big book: `histmersion get <citekey> --fullText true`, read the front
matter and TOC for the thesis and scope, then `mcp__histmersion__patch_source` with `summary`, `topics`,
`regions`, `period` (signed years, BCE negative), `tags`, located `findings`, `notes` with
`[[citekey]]` / `[[slug]]` links, and usually `metadata.status: "foundational"`.

## 4. Push into Calibre

```bash
histmersion library push calibre --body '{"citekey":"<citekey>"}'       # GUI closed
```

An archive.org book is not in the canonical store until this runs; `histmersion library gaps calibre` will keep
saying so.

## 5. Close the acquisition item

An archive.org item carries no DOI, so the import job closes nothing by itself; it lists the open
acquisition items with a similar title (`possible acquisition item #N (similarity …)`) in the
command's output and the job's progress. Close the one that is this book:

```bash
histmersion acquire list
histmersion queue done <id> --status done
```

A lending-only book stays open on the acquire queue — it still needs a purchase, a library copy or
an IA borrow. Add that as the reason:
`histmersion acquire add --body '{"text":"<Book> — archive.org is lending-only; buy/borrow","topic":"<topic>"}'`.

## Done means

The source exists with an OCR'd body and real enrichment, `histmersion library gaps calibre` does not list it,
and the acquire item is either closed or annotated as lending-only.

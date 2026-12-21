# First steps

These steps assume a running next server. See [Installing](install.md) for release availability.
The pictures show the previous interface while the new pages are being finished.
Fetch only sources you may use; read [Responsible use](../responsible-use.md).

## 1. Check that it runs

```bash
histmersion health      # the database and its schema version
histmersion about       # version, health, the job queue, the last backup, how much is stored
```

If the command says it cannot reach Histmersion, see [Troubleshooting](../reference/troubleshooting.md).

## 2. Open the web page

Open <http://localhost:8000> in your browser. On a fresh install it starts with a short setup: your
contact e-mail for finding open papers, the maps to keep, the background data to download — each with a
safe choice already made ([Settings and the first-run setup](../exploring/settings.md)). Then the map
shows places from the gazetteer once the first-run import has finished, and the timeline offers period
presets. There are no sources yet. [The web page](../exploring/web-ui.md) explains every part of it.

<figure markdown="span">
  ![The web page with a small collection loaded: filters and timeline at the top, the map of the eastern Mediterranean with markers and state outlines, the list of sources on the right](../assets/screenshots/home-light.png){ loading=lazy }
  <figcaption>The same page once a collection is in: here twelve open-access papers on the Late Bronze Age.</figcaption>
</figure>

## 3. Bring in a first source

By DOI (a paper's permanent identifier) — Histmersion looks for a legal open-access copy, reads it,
and records its references:

```bash
histmersion ingest 10.1234/example-doi       # use the DOI of a paper you want
histmersion jobs                             # follow the text-recognition job
```

Or from a file you already have (a PDF or EPUB you bought, borrowed or downloaded legally):

```bash
histmersion ingest ~/Downloads/some-book.pdf --citekey author2020_short
```

A **citekey** is the source's short name, by convention the first author, the year and a word:
`cline2014`, `west2007_poetry`. Pick it once; `histmersion rename` changes it later if needed.

More: [Open-access papers](../how-to/open-access-papers.md) and [Books and Calibre](../how-to/books-and-calibre.md).

## 4. Read it

```bash
histmersion get author2020_short                # summary, findings, notes
histmersion get author2020_short --section toc  # its table of contents
histmersion passages author2020_short "Hittite" # every passage that says "Hittite"
```

On the web page, search for it in the sources list and click it.

<figure markdown="span">
  ![A source's window scrolled to its findings: each claim with its confidence, place and years](../assets/screenshots/source-findings.png){ loading=lazy }
  <figcaption>A source's window: what an enriched source looks like — its findings, each with a place and a
  date (step 5).</figcaption>
</figure>

## 5. Add what it says (enrichment)

A new source has text but no summary and no findings yet. The source editor on the web page
changes its details, status, topics, regions, tags, period and summary; `histmersion patch` does
all of that and adds findings too:

```bash
histmersion patch author2020_short --summary "One paragraph on what the book argues."
histmersion patch author2020_short --period=-1600,-1100 --regions Anatolia
histmersion patch author2020_short --add-finding \
  '{"claim":"…what the source says…","region":"Anatolia","lat":39.9,"lon":32.8,"periodStart":-1400,"periodEnd":-1200,"confidence":"medium"}'
```

A finding's `confidence` is one of `high`, `medium`, `low` or `contested`.

Each `patch` changes only what you pass. An AI assistant or the built-in agents can do this for you —
see [Do I need AI?](ai-optional.md).

## 6. The command line, in one minute

The `histmersion` command talks to the server over HTTP; it has no database password of its own.
Every command prints Markdown (readable as plain text); most take `--json` for scripts.

```bash
histmersion --help                         # every command
histmersion search --help                  # one command's options
histmersion search "sea peoples" --limit 30
histmersion search --place anatolia --from -1500 --to -1200
histmersion facets tags                    # which tags exist, with counts
```

`--server <url>` (or `HISTMERSION_SERVER_URL`) points it at another server. The full list:
[Command line](../reference/cli.md).

## 7. Settings

```bash
histmersion config get       # settings and where their values come from
histmersion config reload     # apply an edited settings file without a restart
```

[Configuration](../reference/configuration.md) lists every setting.

## 8. Connect your AI assistant (optional)

If you use Claude Code, Codex, opencode or another assistant that speaks MCP, point it at
`http://localhost:8000/mcp`. [Using your AI assistant](../ai-assistant.md) shows how.

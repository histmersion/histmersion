# Histmersion — Claude Code plugin

Installs the **19 Histmersion skills** and the MCP server connection into a workspace, so an agent
working in (for example) the research wiki queries the corpus, ingests papers, compiles articles and
runs adversarial reviews — all through one plugin install.

| component | what |
|---|---|
| MCP server `histmersion` | every tool of the server's registry, all returning Markdown — see [The MCP tools](#the-mcp-tools) |
| agents | the four review subagents `article-rules-reviewer`, `article-cold-reader`, `article-skeptic`, `article-fixer` — the `review-article` panel |

### Skills — core

| skill | one line |
|---|---|
| `histmersion-query` | answering a research question: `facets` → `search` → `get_source` → `neighbors` → `followups` |
| `histmersion-ingest` | getting sources in (`ingest_doi`, `ingest`, `seed`, Calibre, archive.org) and enriching them with `patch_source` |
| `histmersion-compile` | the writing rules — structure, citation, contradiction-hunting, banned filler — and filing the result with `put_article`/`patch_article` |
| `histmersion-currency` | keeping statuses honest: retraction refresh, `assess`, `followups`, `contested`/`superseded` transitions |
| `histmersion-dev` | build/test/native-image workflow, for changing Histmersion itself |

### Skills — workflows

| skill | one line |
|---|---|
| `trailhead` | start a new research topic from Wikipedia or a search query — harvest primary literature and build an ingest queue |
| `ingest-paper` | ingest one paper by DOI/arXiv/title — fetch, OCR, enrich with findings, topics, regions, period |
| `import-archive` | acquire a book from the Internet Archive (public items only) |
| `import-calibre` | import a purchased book from the local Calibre library |
| `import-file` | import a file the user obtained (a purchase, an author's site, interlibrary loan) |
| `find-followups` | walk the citation graph forward — classify citing papers as confirms/challenges/refutes/supersedes |
| `assess-paper` | retraction/correction/impact check before ingesting or periodically |
| `update-topic` | refresh an existing topic by fetching only the delta since the last expansion |
| `report` | answer a research question and file it as a `report` article with web UI deep links |
| `review-article` | three-agent adversarial review panel + fixer — the gate that makes an article "done" |
| `lint-wiki` | corpus health checks — dangling edges, missing enrichment, contradictions, orphans |
| `bookkeeping` | the three Histmersion queues (`acquire`/`tasks`/`log`) — never create tracker files |
| `sync-calibre` | push every fetched source into Calibre so nothing is missing from the canonical store |
| `enrich-calibre` | audit and fix Calibre library metadata — ISBNs, publishers, authors, tags |

The four review agents and the skills under `plugin/` are **generated** — the interactive Claude Code
rendering of the canonical definitions (`agents/<name>.md`, `skills/<name>/SKILL.md` at the repo root,
which name tools by placeholder, `{{tool:get_source}}`). The server bundles the same definitions for
its own pipelines and renders them for every CLI runtime (`rewrite/design/agents.md`). Edit the
canonical files, then `just plugin`; `AgentTreesSuite` fails while `plugin/` is stale. This README is
written by hand and kept by the generator. A workspace that still has its own `.claude/agents/article-*.md`
or `.claude/skills/` can drop them once the plugin is installed.

### The server-generated copy

A running server (agents on, or `histmersion agent generate`) writes the same plugin, plus its own MCP
connection, as a local marketplace under its data directory, `<data>/agents/claude-code/` (on macOS
`<data>` is `~/Library/Application Support/Histmersion`; marketplace `histmersion-local`, plugin
`histmersion`). Installing from there keeps a workspace on whatever the server generated last:
`/reload-plugins` picks up a regeneration, no reinstall.

## The MCP tools

Every tool the server offers, with its permission and arguments, is in the generated reference,
[`docs/user-guide/reference/mcp-tools.md`](../docs/user-guide/reference/mcp-tools.md): `bash
tools/gen-reference-docs.sh` rewrites it from the server's tool registry, and `--check` refuses a stale page. A
running server's `tools/list` (`POST <public-url>/mcp`) is the authority on what exists.

The CLI is the twin of it: `histmersion <command>`, the same operations, the same Markdown. `SkillSurfaceSuite`
(server tests) checks that every `{{tool:x}}` placeholder and MCP call example in the canonical skills, agents and
writing guide names a tool the server offers, and every `histmersion …` line a command it has.

## Prerequisites

The Histmersion server must be running, and `plugin/.mcp.json` must reach it with the assistant key. The
server draws that key, `mcp.key`, beside the owner key on its first start (ADR 0102). `just mcp-json`
writes `.mcp.json` and `plugin/.mcp.json` (mode 0600, git-ignored) for `$HISTMERSION_PUBLIC_URL`, with the
key from `mcp.key` (or `$HISTMERSION_MCP_TOKEN`) sent as `Authorization: Bearer`:

```bash
cd /path/to/histmersion
HISTMERSION_PUBLIC_URL=http://localhost:8000 just mcp-json
```

Without the key only `version`, `health` and `session` answer; see
[Who can reach your server](../docs/user-guide/how-to/access.md). Check the server:
`curl -fsS "$HISTMERSION_PUBLIC_URL/api/health"`.

## Install (verified on Claude Code, this machine)

Histmersion ships its own **local marketplace** (`.claude-plugin/marketplace.json` at the repo root).

```bash
# from the workspace you want to use it in — e.g. your research project
claude plugin marketplace add /path/to/histmersion
claude plugin install histmersion@histmersion
```

Then restart Claude Code (or start a new session) so the MCP server and skills load.

Notes from verifying these commands:

- The marketplace source **must** be an absolute path or start with `./`. A bare `.` is rejected with
  *"Invalid marketplace source format"*.
- `claude plugin install` takes `plugin@marketplace`; both are named `histmersion`, hence `histmersion@histmersion`.
- Scope defaults to `user` (all workspaces). Use `--scope project` to declare it in the workspace's
  checked-in settings, or `--scope local` for machine-local settings that are not committed. The same
  flag is needed to uninstall: a plugin installed with `--scope local` needs
  `claude plugin uninstall histmersion@histmersion --scope local`.
- Removing the marketplace (`claude plugin marketplace remove histmersion`) also removes plugins installed
  from it.

## Verify

```bash
claude plugin list                  # histmersion@histmersion, enabled
claude plugin details Histmersion       # 19 skills, 1 MCP server
claude plugin validate /path/to/histmersion/plugin
```

The skills and agents are real files (generated), so `claude plugin validate` checks them directly.

Because of that warning, `claude plugin validate /path/to/histmersion/plugin --strict` **fails** (strict
treats warnings as errors). Validate `skills/` with `--strict` instead; the plugin manifest and the
marketplace manifest both pass strict on their own.

## Using it in the research workspace

Installing the plugin does **not** modify anything in the research workspace's own files — it only
adds a marketplace/plugin entry to the settings scope you chose. All 19 skills ship with the plugin;
the workspace no longer needs its own copies in `.claude/skills/`. Remove any leftover `histmersion-*` or
workflow skills from the workspace after confirming the plugin is installed and showing the expected
skill count (`claude plugin details histmersion`).

## OpenCode

OpenCode does not use this plugin directory. A server generates an OpenCode rendering of the same
skills (tools named `histmersion_<tool>`) with an `opencode.json` for the MCP server under
`<data dir>/agents/opencode/interactive/` — point `OPENCODE_CONFIG_DIR` there, or add its `skills`
path to your own config. Inside the Histmersion repo, `.opencode/skill → ../plugin/skills` still
works (the Claude Code rendering). Codex gets its own under `<data dir>/agents/codex/plugin/`
(`codex plugin marketplace add …`).

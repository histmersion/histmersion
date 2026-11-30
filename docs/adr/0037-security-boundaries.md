# 0037. Security boundaries: what a model may reach, what a browser may send, what a page may load

- Status: accepted
- Date: 2026-11-29

## Context

The server is driven by people in a browser, by scripts and the CLI, and by models running agent steps through MCP. A
model chooses tool names, arguments and file paths; a browser page can be made to send requests by another site; a
page shows text and pictures from anywhere. Each boundary below is enforced in one place.

## Decision

**What a model may reach**
- A step's allowlist is the only way a tool reaches a model: the engine's toolbox offers only the allowlisted tools,
  and sttp-ai answers "Tool not found" for a call to anything not offered.
- The agent MCP endpoint is behind a netty gate on every request, whatever the method: no live run token is 401, a
  token for another agent's path is 403, and the bare `/mcp/agent` is routed to the token's own agent, whose MCP server
  holds only that agent's tools. A refusal is answered as every problem is, and a refused request's body chunks are
  dropped, as in the access gate every request passes first.
- A server-side path a caller names (the MCP `ingest` tool's `path`, `seed {dir}`) is read only inside `corpus.dir`:
  while that is empty the path is refused with a problem naming the setting (`histmersion.corpus.dir is empty`), never
  read unconfined with a warning (owner decision of 2026-11-30, issue #172). A file the caller sends itself (an
  upload, the tool's `base64`, the CLI's local `seed`) is not a server path and keeps working. `SafePath.confine` takes
  the directory, not an optional one, so no caller can ask for an unconfined read.
- A tool's arguments decode with the record's Scala defaults for fields the model leaves out (otherwise every
  non-`Option` field is required: `get_source {"citekey":"x"}` was refused for a missing `fullText`), and an argument
  the tool does not know is refused.
- An agent's CLI process starts in an empty temporary working directory, so no project `AGENTS.md`, `.codex/`,
  `.claude/` or `opencode.json` is read.
- A failed AI HTTP call is logged with its message only, never the request, which may carry a key in a header. A key a
  media provider needs travels in a header too (Smithsonian: `X-Api-Key`, which api.data.gov accepts in place of
  `api_key`), never in a URL that could be logged.

**What a browser may send**
- A state-changing request passes when its `Origin` (or, without one, its `Referer`) is an accepted origin. A request
  with neither is no browser page's (the CLI, an MCP client) and carries no cookie a page could ride on, so it passes;
  an origin that does not parse (`null`, from a sandboxed frame or a file) does not.
- A client address in an allowlist is parsed, never looked up: text with a colon is only an IPv6 literal, and
  `::ffff:a.b.c.d` is the IPv4 address it maps.
- Every address `binds` lists besides a wildcard (`0.0.0.0` or `::`, the first one listed) is paired with it: a second
  listener on an address under a wildcard bound on the same port fails on Linux and takes the wildcard's connections
  on macOS, and the JDK binds `0.0.0.0` as the dual-stack `::`, so `0.0.0.0` and `::1` overlap too.

**What a page may load** (`SecurityHeaders`)
- Scripts, styles, fonts and frames come from this server only. MapLibre's workers start from `blob:` addresses;
  styles may be inline, for the values a view sets as CSS custom properties.
- Connections go to this server and to the tile servers the online base maps fetch raster tiles from (`tiles`, plus the
  "Muted" base map's Humanitarian OSM / OSM France server); the vector maps, glyphs and relief come from this server.
- No plugin objects, no `<base>` elsewhere, no form sent elsewhere, and no site may frame a page.
- Images stay open to any address, the one directive the settings cannot list: a media provider's thumbnails and
  pages come from its own hosts (Commons, Europeana, museum IIIF servers, whatever a media plugin returns), and a
  stored summary, note or full text may show an image from any host. `data:` is the favicon and the inline raster
  pictures `Href.image` lets through.
- An interim answer (`100 Continue`) is a bare status line a client reads before sending the body: it gets no headers.

## Consequences

- A new tool reaches no model until a step allowlists it; a new tile server is unreachable from the page until the
  policy lists it.
- Pictures are the one open channel of the page, by design.
- A server with no `corpus.dir` cannot ingest or seed by server path at all; it takes files only as uploads.

## Code

`modules/server/.../domain/automation/agents/Toolbox.scala`, `RunTokenGate.scala`,
`modules/server/.../domain/library/ingest/ToolFiles.scala`, `modules/server/.../server/ServerToolFiles.scala`,
`modules/server/.../server/instance/SeedControllers.scala`, `modules/files/.../util/storage/SafePath.scala`,
`modules/config/.../config/CorpusConfig.scala`,
`modules/server/.../util/mcp/ToolInputs.scala`, `modules/server/.../server/agents/CliProcess.scala`,
`modules/plugin-host/.../pluginhost/HostAiHttp.scala`, `modules/plugins/media/.../Smithsonian.scala`,
`modules/server/.../util/access/` (`Admission`, `Cidr`, `AccessPolicy`, `SecurityHeaders`),
`modules/api/.../api/basemap/BaseMapSource.scala` (`MutedTiles`).

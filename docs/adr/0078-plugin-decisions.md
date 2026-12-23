# 0078. Plugins: one service, built-in first-party plugins, no unauthorised source in this repository

- Status: accepted (decided 2026-10-18 and 2026-10-19; recorded from the retired `docs/research-plugins.md` §2.2, §14
  and §22)
- Date: 2026-12-23

## Context

The plugin study of October 2026 asked how sources, media collections, event catalogues and later AI providers could
be added without changing the server, inside a native image, and without the repository (to be open-sourced) carrying
anything it should not. The owner answered its questions on 2026-10-18 (D1–D8) and asked the next day to "consider
making AI provider a plugin as well". The rewrite keeps the result (`rewrite/design/plugins.md`) and changes only the
authority a plugin gets.

## Decision

- **One ServiceLoader service type**, `Plugin`. A plugin is not "a source fetcher" or "a media collection": one plugin
  may add to several parts of the app at once (a portal's fetcher, collection and catalogue sharing one client and one
  config). It defines its config type and reader, the host decodes its block (`histmersion.plugins.<id>`) layered over
  the plugin's defaults and passes the typed value to `register`, and the plugin adds to whichever registries it
  extends. A plugin never sees raw HOCON. Config is reloaded in place, over a component graph with no global JDBC.
- **D1 — module.** `plugin-api` is its own module. It holds the interfaces plugins compile against and nothing else;
  plugins never see implementations.
- **D2 — first-party plugins** are built into the image, and each one can be disabled by config.
- **D3 — unauthorised sources** may exist as plugins, but they do not live in, and are not mentioned anywhere in, the
  Histmersion repository. The host runs an unauthorised fetcher only when config allows it, and never on the
  legal-only path. ResearchGate gets no fetcher; a JSTOR fetcher is not possible inside JSTOR's terms.
- **D4 — each open-access index is its own plugin** (`oa-unpaywall`, `oa-core`, `oa-openalex`, `oa-landing`), each
  with its own switch and only the settings it uses.
- **D5 — building the native image locally is the default** at install, with a prebuilt fallback (ADR 0001).
- **D6 — signing is optional** (ADR 0003). When provenance is configured and the key is missing, a relink refuses
  ("the user asked for the guarantee") unless the person passes the explicit opt-out; when it is not configured, the
  plugin status says the binary is unsigned. Nothing is silent.
- **D7 — paid sources:** plugins with credentials are allowed. Credentials are passed as secret references, and each
  plugin implements only what its provider's terms permit.
- **D8 — installing a plugin:** Maven coordinates are one way among several: a jar dropped into the plugins
  directory, `plugin add <path>`, `plugin add <url>` (checksum shown, optionally verified), and
  `plugin add <group:artifact:version>`.
- **AI providers are plugins too** (2026-10-19): the HTTP providers first, the command-line runtimes after them.

Rejected: one ServiceLoader service per kind of extension (spike A's first shape); a single `oa-index` plugin for every
open-access index; falling back to JVM mode when a local build fails (the prebuilt binary is the fallback).

## Consequences

- A new kind of extension is a registry in the plugin context, not a new service type.
- The repository can be published without naming any unauthorised source.
- Each open-access index can be switched off on its own, and switching it off stops its requests.

## Code

- `modules/plugin-api/src/main/scala/com/histmersion/plugin/api/Plugin.scala`
- `modules/util/plugins` (discovery, config layering, registries, reload) and
  `modules/util/plugins/infra/src/main/scala/com/histmersion/util/plugins/FetchChain.scala` (the legal gate)
- `modules/plugins/fetchers`, `modules/plugins/ai-http`, `modules/plugins/ai-cli`
- `scripts/bundle/relink.sh`, `rewrite/design/plugins.md`

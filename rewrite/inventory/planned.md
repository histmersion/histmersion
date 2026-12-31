# Planned functionality

Sources: the open issues of `histmersion/histmersion` on 2026-12-04 (`gh issue list --state open --limit 200`, 108
issues), the register (#49), the design reviews (#132 with the review of 2026-11-17, #61 and #62 with the reviews of
2026-11-19). Refactor bookkeeping is left out (comment removal #68, the census and collapse slices #55–#60, ratchet
and lint follow-ups, flakes of the current code #71 #142 #144 #178, history purges #52, current-code cleanups #165–#170):
the rewrite does not carry the current code, so those have no counterpart. Design rules from the register are in
`../enforcement.md`, not here; an item below that is also a design rule says so.

**When** says where the plan puts it: **core** = built into the new app before the cut-over because the design depends
on it (retrofitting it later is the reason this rewrite exists); **parity+** = small, built with its feature's
milestone; **after** = after the cut-over (`../roadmap.md` M13+), with its seam reserved in the design.

## 1. Access, accounts, permissions

| item | source | when |
|---|---|---|
| A `Principal` (person, agent run on behalf of a person, system job, anonymous on a trusted network) resolved for every request in the operation registry, not in netty handlers; constant-time key comparison | G69, #132 | core |
| Reads gated like writes; only declared public operations (version, health, sign-in) answer anonymously | G70 | core |
| Host and Origin checked on every request; no start on a non-loopback bind without authentication | G71 | core |
| One operation registry: REST, MCP and CLI are projections of `Operation(id, input, output, permission, surfaces)`; `/api/session` entitlements; the web shows only what the caller may do | G72, #132 | core |
| Secrets are one type that cannot be printed or serialised | G73 | core |
| CLI credentials never on the command line (token file or environment) | G74 | core |
| The SQL hatch (`query`) cannot read authentication or personal tables | G75 | core |
| A permission list with roles as settings (E33); agents capped at the rights of whoever started them, scheduled runs with a configured role (E34) | G114 part 2, #62 | core |
| Every request the page makes is authorised the same way; the key is not readable by script | G106 | core |
| Accounts and sign-in: accounts and roles in config, password hashes by secret reference, sessions and personal access tokens in the database, `histmersion people …`, a local token file for the CLI and MCP shim | #99, ADR 0082 | after (seam: `Principal.Person(User.Id)` and `Self` from day one) |
| Creating POSTs are idempotent, by key or by nature (`queue add`, `start_run`) | G124 | core |
| Concurrent edits cannot silently overwrite each other: every patch/put carries a revision, 409 on conflict (E39: before publishing); internal read-modify-write too | G85, B5 | core |
| Agent runtimes reach the agent MCP endpoint on loopback by default; every refusal logged with its reason | #117 | parity+ |
| CSP: plugin-declared image hosts, proxied stored images, sanitised SVG, `rel` tokens kept | #63 | parity+ |
| No GET writes except named caches and the log; bundle export, event links and searches become explicit actions (E43) | #133 | core |

## 2. Plugins

| item | source | when |
|---|---|---|
| plugin-api gets its own small error type, not the internal Problem ADT (E38) | #134, G87 | core |
| A plugin gets only what it declares: manifest grants (HTTP hosts, file roots, tools, registries), an attenuated `Context` per plugin, an allow-list bytecode scan at `plugin add`, relink pre-flight and in the testkit; the allow-list for third-party trust (E35) | G120, #132 | core |
| One guard around every plugin call: linkage errors, nulls and overruns contained | G119 | core |
| The SPI version is tied to the SPI surface | G99 | core |
| CLI command descriptors from the server (E36), one "local library" collection notion (Calibre, Zotero) with options as data, data-only web plugin panels | #135 | core for descriptors; after for Zotero and web panels |
| Command-line AI runtimes (claude-code, codex, opencode) as first-party plugins (SPI-9) | G40, #162 | core |
| OCR providers as plugins; the bundled converter becomes one | #107 | after (seam: an `OcrProvider` SPI kind) |
| Built-in gazetteers (Pleiades, GeoNames, Wikidata extract, TGN, …) as plugins | #92 | parity+ for the SPI; after for the remaining sources |
| `media covers` reads Calibre on the server | #100 | core (falls out of the collection design) |
| Rijksmuseum media collection (keyless Linked Art) | #83 | after |
| Mistral Vibe as an AI provider | #75 | after |
| Binary-compatibility checks (MiMa) for plugin-api at the first release | #86 | after (release) |
| Snapshot publication and signing of plugin-api and testkit | #80 | after |
| Crema runtime plugin loading re-tested on each GraalVM release; verdict as an ADR | #136, #137 | after |

## 3. Automation, goals, agents

| item | source | when |
|---|---|---|
| Goals say why they are not finishing: what waits on the owner; divergence detected | #121 | parity+ |
| Goal status history (from, to, when, creator), progress, rate and an estimated finish | #124 | parity+ |
| The unfinished-goals limit does not count parents blocked on unplanned children; stopped reviews reopen | #125 | parity+ |
| A done-definition per goal, approved with the plan; a convergence check that pauses spawning | #126 | parity+ |
| Dropped proposals and empty sweeps become goal-linked work; sweeps find relevant candidates | #127 | parity+ |
| Every hold, drop and starve reason shown on its goal (page, overview, CLI, MCP) | #128 | parity+ |
| A scheduler view and a user-guide page on scheduling | #129 | parity+ |
| The scheduler tick never blocks on a candidate search; a dry pass does not count its own starts | #130 | core (falls out of the runtime design) |
| A relevance check before auto-ingest links a paper to a goal; report of existing suspect links | #131 | parity+ |
| "Needs your decision" separates approvals the autopilot will decide from those waiting for the owner | #148 | parity+ |
| A held auto approval shows its decide-by date (`approvals.auto_wait`) | #72 | parity+ |
| Runless manager items counted under their own pipeline | #11 | parity+ |
| Cost per task advanced and comparing models on results (from VirtusLab's Orca) | #48 | after |
| Switch AI providers on and off from the web UI; a clear state when none is on | #116 | parity+ |
| Local models: a measured trial on the extractor role, then local embeddings | #82 | after |
| Semantic search | #865 | after |
| Notifications: one server-side feed, an in-app inbox, CLI and MCP | #95 | after (seam: the structured log's typed events) |
| A research assistant in the app (progress, creating goals and tasks, job status) | #112 | after |
| An admin assistant (configuration, debugging, fixing jobs) | #113 | after |
| Workflow floor: an isometric live view of the pipelines and where work stalls | #149 | after |
| Development context in the Histmersion repo; research sessions use the app only | #114 | after |

## 4. Library and acquisition

| item | source | when |
|---|---|---|
| Open-access acquire items fetched despite bot walls and timeouts; copies nobody lists found | #176 | parity+ |
| Fetched originals reach Calibre automatically | #97 | parity+ |
| Edited books, corporate authors and non-Latin names get proper authors and citekeys | #98 | parity+ |
| Stored bodies hold no host-path figure links (a one-off, idempotent migration; normalise at import) | #164 | core (data check at cut-over) |
| The Calibre gaps listing always carries `storedOriginal` | #163 | core |
| `patch --json` takes the patch and still reports failures as JSON | #14 | core (falls out of the CLI design) |
| A refused request body keeps its typed problem (`Undeclared`, `Misplaced`) | #73 | core |

## 5. Catalogue and media

| item | source | when |
|---|---|---|
| Deterministic, order-independent place merge (a semilattice over gazetteer observations) | #91 | after (seam: observations stored per source) |
| Gazetteer coverage: dating, OSM heritage, national registers | #90 | after |
| Pleiades import keeps more of the record; the place card shows it | #89 | after |
| Period presets beyond Europe and the Near East | #88 | after |
| Verify the Global Volcanism Program licence and citation text | #85 | parity+ |
| Timeline: astronomical ↔ historical year conversions with the BCE shift | #153, G86 (E42: years without 0) | core |

## 6. Web UI

| item | source | when |
|---|---|---|
| The minimised-windows bar does not cover the timeline | #96 | core |
| Lists without pagination: virtualised rendering of thousands of entries | #102 | core for the list component; parity+ per list |
| The 100 ms rule covers the panel a keystroke or drag changes | G108 | core |
| Typed state keys, one path function, DOM casts only in the map facade | G110 | core |
| The web UI works offline (cached reads, writes refused, drafts kept, 250 MB + 100 MB tiles) | #64 | after (seam: one request type with cache states) |
| An interactive tutorial | #106 | after |
| Structured-log follow-ups: a "What happened" tab, provider names, Activity from the log | #65 | parity+ |
| Settings › People and access says what it does without a caveat | #168 | core |

## 7. Platform, deployment, operations

| item | source | when |
|---|---|---|
| Use an existing PostgreSQL instead of the bundled one | #103 | after (seam: the runtime supervisor is optional by config) |
| S3-compatible object storage for originals, figures and caches | #108 | after (seam: `util.storage` stores are an interface) |
| Docker images for remote deployment | #110 | after |
| OpenTelemetry export with a lean local viewer | #109 | after |
| Outgoing HTTP through a proxy or VPN, every request including plugins | #105 | core for the one HTTP client; parity+ for the setting |
| A desktop app wrapper, evaluated | #104 | after |
| OCR without shipping Python (JVM/native OCR experiment) | #101 | after |
| Converter: page numbers and running heads kept out of book text; docling and pymupdf4llm upgrades | #93, #94 | parity+ (converter is not rewritten) |
| One memory budget for the bundled Postgres | #81 | parity+ |
| PostgreSQL 19 for the bundled runtime | #76 | after |
| Windows bundles | #77 | after |
| GraalVM 25.6 | #120 | core (M0 pins the current release) |
| CI builds the native image on every PR | #70 | core |
| Bundle export streams from the first byte | #139 | core |
| Data-safety follow-ups: restored-copy schema diff, no discarded file-store outcome, deferred write permits | #66 | core |
| Clear the Dependabot alerts | #79 | core (fresh dependency set) |
| Refresh the docs site against the finished app (last item) | #87 | M12 |
| Credentials how-to: the Semantic Scholar key | #84 | parity+ |
| Research: capabilities in the type system; inline traits for the newtype kernel | #118, #138 | core (capture checking adopted by the owner on 2026-12-04, `../design/capabilities.md`; inline traits in `../design/kernel.md`; spikes in M0) |

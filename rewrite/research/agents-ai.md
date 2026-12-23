# T3 research: agent surfaces and AI (2026-12-23)

Status: **research for the owner**. It covers the T3 theme of the post-cut-over roadmap
(`git show plan-post-cutover-roadmap:rewrite/post-cutover-roadmap.md`, §3, §10–§12): the MCP redesign
(`../design/mcp-redesign.md`, Q2–Q9), corpus chat #696 (`../design/post-cutover.md` §2, CQ1–CQ10), artifacts #697
(§3, AQ1–AQ11), and #112, #113, #114, #82 and #75. Nothing here is built. The designs stay the base. This document checks
them against the code that lands next (`m9-stack` at `6aa025515b`), against the owner's decisions of 2026-12-22/23,
and against the outside facts that have changed. Then it turns every open question into a recommendation that is
concrete enough to implement.

Paths without a prefix are on `m9-stack` under `modules/`. `A/` stands for
`automation/model/src/main/scala/com/histmersion/domain/automation/`, and `R/` for
`operations/src/main/scala/com/histmersion/operations/registry/`.

Contents: §0 inputs and what changed. §1 the prerequisite: keys with roles. §2 the MCP redesign and Q2–Q9. §3 chat
and CQ1–CQ10. §4 artifacts and AQ1–AQ11. §5 #112. §6 #113. §7 #114. §8 #82. §9 #75. §10 implementation order. §11
every owner question in one table.

## 0. Inputs, decisions applied, and what changed since the designs

**Owner decisions applied** (each is binding below, and none is reopened):

| # | decision | consequence in this document |
|---|---|---|
| O1 | The MCP redesign follows the cut-over (Q1 answered) | T0–T5 start in week 1 of lane B (§10) |
| O2 | Every caller authenticates with a key, and MCP clients get a **non-admin** key | a new prerequisite slice, K0 (§1): named keys, each bound to a role. It changes Q3, Q9 and the `admin` toolset |
| O3 | Chat: the model may only use Histmersion's MCP (read/query), with no tools, files or programs | CQ1, CQ6, CQ9 and CQ10 are recommended within it. The chat role's builtins are empty by law (§3.3) |
| O4 | Artifacts are versioned like articles (AQ12), generated inside Histmersion, with no third-party tools | AQ1, AQ4 and AQ10: no CDN, no outside library at run time, no outside generator. Everything the page loads is served by Histmersion |

**What changed outside since the designs were written:**

1. **MCP 2026-07-28 is the current revision** (published; the next revisions target 2027-03/09). The design cited
   2025-06-18. The changes that matter here
   ([changelog](https://modelcontextprotocol.io/specification/2026-07-28/changelog)):
   - Protocol sessions and `Mcp-Session-Id` are removed. `tools/list` "no longer var[ies] per-connection". Any
     state a server keeps across calls is "explicit, server-minted handles passed as ordinary tool arguments". This
     decides Q2 (which toolsets a client gets must be in the URL or the credential, not in a session) and Q9 (no
     per-session creator: it goes in a header or the key).
   - The `initialize` handshake is gone. Every request carries the protocol version and client capabilities in
     `_meta`, and the server must implement `server/discover`.
   - **Multi Round-Trip Requests**: a tool may answer `resultType: "input_required"` with `inputRequests`
     (elicitation among them), and the client retries with `inputResponses`. This is the protocol's own confirmation
     path (Q3, #112, #113).
   - `tools/list` SHOULD come in a deterministic order, and list results carry `ttlMs` and `cacheScope`.
   - `structuredContent` may be any JSON value, and `inputSchema`/`outputSchema` any JSON Schema 2020-12 (Q4).
   - Sampling, Roots and Logging are deprecated. Histmersion uses none of them.

   Next serves MCP through **Chimp 0.6.0** (`project/enforcement/Versions.scala:18` on m9-stack), declared with
   `NoStructuredOutput`, `outputSchema = None` and `annotations = None` (`R/Mcp.scala:15,130–131,157–159`). Whether
   Chimp speaks 2026-07-28 must be checked in T1 (`cellar get-external com.softwaremill.chimp:chimp-server_3`). If it
   does not, T1 either upgrades it or keeps answering 2025-11-25, which current clients still accept. That is a
   risk with a fallback, not a blocker.
2. **The research workspace no longer exists.** `~/Documents/research` was retired on 2026-12-11. Research sessions
   now run in this repository, whose `.claude/skills` links the 18 research skills (`plugin/skills/*`) beside the
   dev skills (`docs/contributing/*`). The shipped plugin also carries the dev skill `histmersion-dev`
   (`plugin/skills/histmersion-dev`). #114 assumed the opposite starting point. §7 re-scopes it.
3. **Every live role runs on personal-plan CLI runtimes.** `agent_role_chains` (live, read 2026-12-23): every role is
   `{codex:…, claude-code:…}`. A provider with `AiCapabilities.Feature.PersonalPlan` is refused while the server
   listens beyond loopback (`plugin-api/.../AiCapabilities.scala:30–33`;
   `automation/infra/.../models/PluginModelClients.scala:78`). So chat from a phone over the tailnet would find **no
   usable model** today unless an HTTP provider (`ai-anthropic`, `ai-openai` with the user's key) or `ai-local` is
   configured. This becomes CQ11 (§3.11).

## 1. Prerequisite K0: named keys with roles (from decision O2)

**Problem.** One key exists, and it acts as the owner. `Access.key: Option[Secret[Access.Written]]`
(`util/settings/model/.../Access.scala:20`) is the only credential. A keyed request is admitted as
`Admission.Keyed` and becomes `Principal.Local` (`server/.../ServerAuthentication.scala:29–33`). `ServerPolicy` gives
`Local` and `Person` the `trusted` role (`server/.../ServerPolicy.scala:10–13`). An MCP client that holds the key
holds every permission, including `settings.write`, `data.backup` and `lint.fix`. That matches #99's interim rule
("the single key acts as the owner", 2026-11-17), and O2 replaces it.

**Options.**

- (a) **Named keys in settings, each bound to a role from `roles.*`.** `Access.keys: Vector[Access.Key(id, hash,
  role)]`, and a new `Principal.Keyed(id: KeyId)` that `ServerPolicy` maps to that key's role. The existing key
  becomes `owner` with role `trusted`. `just mcp-json` mints a `research` key for `.mcp.json`.
- (b) Accounts first (#99), with per-account keys. This is the right end state, but #99 is T9, sized in weeks and
  blocked on its standards work.
- (c) One extra hard-coded "mcp" key. This is a special case that (a) generalises at the same cost.

**Recommendation: (a).** It is the account model's first brick: #99 later attaches keys to accounts instead of to
settings.

- **Storage:** settings only (`histmersion.access.keys.<id> { hash, role, created, note }`), with hashes and no
  plain keys, through the existing `Secret` path. No migration is needed.
- **Roles:** `roles.trusted` (today's), `roles.researcher` (all reads plus `library|research|catalogue|media.write`
  and `personal.*`, but no `settings.write`, `data.backup` or `lint.fix`), and `roles.reader` (reads only). These are
  three settings blocks in `reference.conf` beside `roles.trusted`/`roles.anonymous`, read by `RolesConfig`.
- **Operations** (REST + CLI; MCP only in the `admin` toolset, §2): `key_create {id, role, note}` returns the key
  once. `key_list` returns ids, roles, created and last used, never the key. `key_revoke {id}`. Permission:
  `settings.write`. The CLI command is `histmersion key create research --role researcher` and so on.
- **Twins:** keys live in settings, so the twins are the settings service's existing `InMemory`, and no new
  service is needed. The `Access` decision stays pure.
- **Laws (pure, in `util/settings` tests):** a request with key k is admitted with exactly k's role; a revoked key is
  `WrongKey`; no two keys verify the same text; `key_list` output never contains key material (a property over
  generated keys). The generated operation × principal test (G70) gains the `Keyed(researcher)` and
  `Keyed(reader)` columns: every `settings.write` operation answers `Forbidden(settings.write)` to both.
- **Attribution:** `Principal.Keyed(id)` is recorded as the creator's principal, so a write from the research key
  says `key:research`. This is the base of Q9.
- **Trusted network:** O2 says *every caller* authenticates. Today a trusted network needs no key (`Access.scala:38`).
  K0 adds `access.trusted-needs-key` (default `true` for MCP and REST bearers, `false` for the web page's cookie
  session on loopback, so a single person on their machine still never signs in, as #99 requires). See owner
  question K-Q1.

**Size** 3–4 lane-days. **Order:** first in lane B, before T1, because toolset listing (Q2), Q3 and Q9 build on it.
**Risk:** L. The `Access` decision is already pure and tested.

## 2. The MCP redesign (design `../design/mcp-redesign.md`)

### 2.1 The problem, re-checked on m9-stack

The design's P1–P8 hold. Re-checked on m9-stack:

- **One tool per operation, generated.** `Registry.tools` (`R/Registry.scala:67`) is called once per catalogue: 47
  `registry.tools[…]` lines in `server/.../Composition.scala` from line 2424.
- **Every call is re-parsed as an in-process HTTP request.** `Tool.request` builds it
  (`R/Tool.scala:36`), and a JSON body sits under the argument `body` (`R/Tool.scala:102`).
- **Refusals are plain text.** `ToolResult.error(text)` (`R/Mcp.scala:137,167`) carries no structured content, and
  no tool has annotations (`R/Mcp.scala:131,159`).
- **One generic cut for every tool.** The cut trailer is the same everywhere (`R/Mcp.scala:185–190`), and the cap is
  `mcp.result-max-chars = 100000` (`util/settings/config/.../reference.conf:531`), against the agents' 8 000
  (`reference.conf:1742`).
- **Listing** filters by the principal's permissions alone (`R/Mcp.scala:245–247`).
- **Two projections of one controller set.** The embedded agents see ten hand-written contributions
  (`library/surface/.../agents/LibraryAgentTools.scala`, `research/surface/.../agents/ResearchAgentTools.scala`),
  lent per step by `Toolbox.lent` (`A/agents/Toolbox.scala:25–47`). Their grants are tuples
  (`A/agents/AgentDefinition.scala:22–53`), and their reads are four area flags
  (`A/agents/AgentTool.scala:40,48–49`).

The two projections are the root cause. The redesign keeps one projection (§5.4's `ToolDeclaration`) for both
endpoints.

### 2.2 Slices and sizes (the design's §7, with this document's additions)

| slice | contents | adds to the design | lane-days |
|---|---|---|---:|
| K0 | named keys with roles (§1) | new, from O2 | 3–4 |
| T0 | eval set and baseline | the baseline runs on the **live chains** (codex, claude-code) and on `ai-local` if one is configured (§8 shares the harness) | 2.5–5 |
| T1 | the `operations.tools` projection | the protocol check (2026-07-28 or 2025-11-25 through Chimp); `server/discover`; deterministic `tools/list` order (a law); toolset by path (Q2) | 5 |
| T2 | the research toolset | folds #140 (the bridges sit in the deleted hand-written tools, roadmap §10); adds the R4 references to every answer, which chat's citation check needs (`post-cutover.md` §5 item 2) | 5–7.5 |
| T3 | curation | the write policy of Q3 (revision required on replace and remove; MRTR confirmation where the client supports it) | 5 |
| T4 | acquisition and automation | — | 2.5–5 |
| T5 | instructions and docs | carries #114 (§7) | 2.5 |

Total with K0: **26–34 lane-days.**

### 2.3 Q2: toolsets, by path or by parameter, and the default set

**Problem.** A client should see about ten tools, not 160. How does it say which groups it wants?

**Options.** (a) One path per toolset (`/mcp/research`, `/mcp/curation`, …), with `/mcp` meaning the default set.
(b) One `/mcp` with a `toolsets` query parameter. (c) Toolsets bound to the key (O2): the key's role decides.

**Analysis.** Under 2026-07-28 a list depends only on the request, never on a connection. Path, query parameter and
`Authorization` header are all per request, so each option is legal. They differ in what they cost:

- A path is cache-friendly (`cacheScope: private`, one `ttlMs` per path). It is visible in `.mcp.json`, and it is the
  shape the agent endpoint already has (`/mcp/agent/<definition>`, `R/Mcp.scala:74–101`).
- A parameter needs a parser and an order rule for combined sets.
- (c) alone hides the choice. A `trusted` key would list everything again (P1).

**Recommendation: (a) paths, intersected with the key's role (c).**

- Paths: `/mcp/research`, `/mcp/curation`, `/mcp/acquisition`, `/mcp/automation` and `/mcp/admin`. `/mcp` is
  research + curation + acquisition, the design's default.
- A tool is listed when its toolset is on the path **and** at least one of its kinds is callable under the key's
  role (R8).
- `/mcp/admin` lists nothing for a non-admin key: every admin tool needs `settings.*`. That is O2's non-admin rule
  made visible.
- `.mcp.json` gets one server, `histmersion`, at `/mcp` with the `research` key. A person who wants automation adds
  `/mcp/automation` as a second server.
- **Law:** for every (path, role), `tools/list` equals
  `toolsets(path).tools.filter(callable(role))`, sorted by name.
- **Test:** a snapshot per (path, role) in `ContractSnapshotSuite`'s successor.

**Owner question Q2:** "Toolsets by URL path, filtered by the key's role, with `/mcp` = research + curation +
acquisition?" Recommended: **yes**.

### 2.4 Q3: do interactive sessions write directly or propose?

**Problem.** Interactive sessions write corpus records today (`put_source`, `patch_article`). Embedded agents only
propose ("agents read; people write", `../design/agents.md` §2). An interactive session is the person driving a
model. O2 now gives it a non-admin key, so it can no longer touch settings, but it can still erase a source with a
`put_source` that omits fields.

**Options.**

- (a) Direct writes, as today.
- (b) Every write proposes through M9 approvals (`ProposalEffect`), and the person approves in the web UI.
- (c) **Direct writes under a non-admin key, with guard rails per kind of write**:
  - additive writes (create, patch, link) go through directly;
  - destructive writes (`mode: replace`, `remove`, `rename`) require the record's `revision` (G85), so a stale
    model cannot overwrite what it did not read;
  - when the client declares the elicitation capability, a destructive write answers `input_required` with a
    confirmation request (MRTR) first; when the client does not, `destructiveHint: true` lets it ask the person
    itself.

**Analysis.** (b) would make the compile and ingest skills unusable interactively: a compile writes dozens of
records. The person *is* present in an interactive session, and the client (Claude Code, Codex) already asks
before a tool call unless the person allowed it. MRTR is the protocol's way to ask again, server-side, for the few
calls that destroy data.

**Recommendation: (c).**

- **Implementation in T1/T3:** `ToolDeclaration.shaping` gains `Tool.Guard.{None, Revision, Confirm}`, derived
  from the operation's declared effect (replace, remove and rename map to `Confirm`, which implies `Revision`).
- The confirmation is an `InputRequiredResult` whose `requestState` is a server-minted, HMAC-signed handle over
  (key id, tool, canonical arguments, expiry). A retry with an accepting `inputResponses` and the same handle runs
  the call exactly once (G124 idempotency).
- **Laws:** a `Confirm` tool never writes on its first call; a handle verifies only for the same key, tool and
  arguments; an expired or replayed handle is refused. These are pure tests over `Tool.Guard`.
- **Contract test:** on both twins, `save_source mode=replace` without `revision` is `Refused(RevisionRequired)` and
  writes nothing.

**Owner question Q3:** "Interactive sessions keep direct writes, with replace/remove/rename needing the revision and
a server-side confirmation when the client supports it?" Recommended: **yes**. Embedded agents keep proposing.

### 2.5 Q4: Markdown only, or also `structuredContent`?

**Problem.** Do tool answers carry a machine-readable copy?

**Options.** (a) Markdown text only, with structured refusals (R7). (b) Markdown by default, plus
`structuredContent` with an `outputSchema` when `format: json` is asked.

**Analysis.** The research tools' consumers are models. Markdown with R4 references is denser than JSON (the design's
P4 history), and chat's citation check reads the references out of the text. No consumer today needs JSON from MCP:
the web page and the CLI use REST. Under 2026-07-28 `structuredContent` may be any value, so adding it later is
cheap. Every operation's wire record is Kindlings-derived, and its schema is free.

**Recommendation: (a) for answers, structured content for refusals.**

- Refusals carry `{problems:[{outcome, group, case, field?, message, hint?, suggestions?}]}`.
- `format: json` is added when a concrete consumer appears; T1's projection keeps `outputSchema` derivable, so it is
  a one-day change.
- **Law:** every refusal's text equals its problems' messages joined, and its `structuredContent` decodes back to the
  same problems.

**Owner question Q4:** "Markdown answers only, with structured refusals; JSON output later on demand?" Recommended:
**yes**.

### 2.6 Q5: keep raw `sql`?

**Problem.** The `sql` tool is the escape hatch: 1 572 agent calls so far. It is also where agents read whole
tables.

**What next does.** The dedicated query role reads every public table except the log and personal tables:
`GRANT SELECT ON ALL TABLES …` followed by `REVOKE … log_events, log_writes, log_counts` and
`… bookmarks, notes, read_marks` (`util/database/infra/.../QueryAccess.scala:157–162`). It runs read-only with a
statement timeout and a row cap.

**Options.** (a) Keep it in `research` and for the reviewer, fixer and skeptic roles. (b) Keep it in an opt-in
toolset only. (c) Remove it.

**Recommendation: (a), with three fixes.**

1. **The revoke list follows a rule.** The tables a data contribution marks `personal` or `conversation` are revoked
   by construction, not by a hand list: chat's tables (§3), `agent_state` (it holds the person's notes to agents)
   and `ui_seen`. **Law:** every table whose contribution is marked personal is absent from the query role's
   readable relations (`QueryAccess.readableRelations`).
2. **A timeout never answers the schema dump.** The design's P4 records a 16 000-character schema dump after a
   statement timeout. A refusal is the problem alone, plus `describe: true` as its hint.
3. **The cap is per role.** It is `agents.tools.query-max-rows` (50) for agents, and the same for `/mcp` from T1.

Chat gets no `sql` (CQ6).

**Owner question Q5:** "Keep `sql` for interactive sessions and the three review roles, with personal and
conversation tables revoked by rule?" Recommended: **yes**.

### 2.7 Q6: verb-first names (R3) or entity-first?

**Problem.** The design proposes bare verbs for reads and `save_<entity>` for writes. The alternative groups by
entity.

**Analysis.** Clients that defer tools behind a search (Claude Code does so with many MCP tools) match on name and
description, and a client prefixes every name with its server (`mcp__histmersion__search`). With about ten tools per
path, grouping by entity buys nothing. The research tools are cross-entity by design (`read source:x article:y`),
so entity-first names would bring back one tool per entity.

**Recommendation: R3 as designed.**

- **Check:** the T5 generator lint refuses a tool name outside R3's grammar
  (`^(search|tally|read|related|passages|places|sql|check|memory|discover|acquire|candidates|runs|approvals|managers|worklist|repair|link|rename|remove|save_[a-z]+)$`
  for the non-admin toolsets).

**Owner question Q6:** "Verb-first names as R3 proposes?" Recommended: **yes**.

### 2.8 Q7: does the CLI follow the consolidation?

**Problem.** Should the CLI regroup its commands the way MCP regroups its tools?

**Analysis.** The CLI is generated per operation from the descriptors. A person types commands and reads `--help`,
while an agent spends tokens per tool listed. The batched operations of Q8 reach the CLI anyway
(`histmersion passages "<q>" ck1 ck2 …`). The interactive sessions that call the CLI rather than MCP are the case
where consolidation would help. They are rare after T5, because the skills use MCP.

**Recommendation: the CLI stays per operation.**

- It gains only the batched forms (Q8) and `histmersion resolve <kind>:<key>` for the R4 references.
- **Check:** no MCP tool lacks an operation reachable on the CLI, unless the operation states a `Surfaces.Only`
  rationale (an existing kind of rule).

**Owner question Q7:** "CLI stays one command per operation?" Recommended: **yes**.

### 2.9 Q8: batched reads as operation changes, or fan-out in the tool?

**Problem.** Agents call the same read once per source (P3). Where does the batching go?

**Analysis.** Fan-out in the tool keeps one round-trip per ref inside the server: N handler calls, N transactions
and N renderings. That is acceptable for the model's tokens, but every surface's answer then diverges. An operation
that takes `NonEmptyVector[Citekey]` (max 20) makes the batching one query (`ShowPassages` over `= ANY($citekeys)`).
It reaches REST and the CLI too, and it is testable on both twins.

**Recommendation: operation changes** for `ShowPassages`, `Neighbors` and `ShowView`. Fan-out is allowed only for
`read` across *kinds* (a source and a place in one call), which is a fixed list of reads (R1).

- **Laws (contract suite, both twins):** the answer for `[c]` equals the old single answer; the answer for
  `c1…cn` equals the concatenation of the answers for each `ci` in input order; a duplicate ref answers once; an
  unknown ref answers a per-ref `NotFound` with suggestions and does not fail the others.

**Owner question Q8:** "Batched reads as operation changes (REST and CLI get them)?" Recommended: **yes**.

### 2.10 Q9: attribution per call or per session

**Problem.** Today every write call passes `createdBy`. The design asks whether a session could declare its creator
once.

**What changed.** 2026-07-28 removes sessions, so "per session" means per request: a header or the key. O2 gives
every client a named key. The ADR 0029 model is
`Creator.Automated(plugin, workflow, agent, surface)` with `Surface ∈ {Rest, Mcp, Cli, Web, Internal}`
(`domain-kernel/.../creator/Creator.scala:7–20`).

**Options.**

- (a) Per call, as today.
- (b) A header the generated `.mcp.json` sets (`X-Histmersion-Creator: claude-code/opus`), overridable per call.
- (c) **Derived**:
  - the surface is `Mcp` from the endpoint;
  - the principal is the key (`Principal.Keyed(research)`);
  - the agent is `Creator.Agent.Model(definition, provider, model)` read from MCP's
    `io.modelcontextprotocol/clientInfo` in `_meta`, which 2026-07-28 says clients SHOULD send on every request,
    with header (b) as the fallback for clients that do not send it;
  - a per-call `createdBy` stays allowed only as a refinement of the same principal.

**Recommendation: (c).** The model rarely knows its own exact model id, so asking it per call records guesses.

- **Laws:** a write's recorded principal always equals the authenticated key (a call cannot claim another
  principal); with no clientInfo and no header, the agent part is `Part.Unrecorded`, never invented.
- **Contract:** a `save_*` on both twins records `Creator.Automated(_, _, Known(…), Known(Mcp))` with the key's
  principal.

**Owner question Q9:** "Creator from the key + the client's declared identity, no per-call `createdBy` needed?"
Recommended: **yes**.

## 3. #696 Chat with the corpus (design `../design/post-cutover.md` §2)

### 3.1 The problem and what next has

A person asks questions of the corpus on a chosen model, and the model may only read (O3). Next has the engine
(runs, steps, `ToolLoop`: `A/models/ToolLoop.scala`), per-step tool lending (`Toolbox.lent`), the agent MCP endpoint
for CLI runtimes (`R/Mcp.scala:74`, `automation/surface/.../agents/LentTools.scala`), model chains and budgets
(`A/models/{Chain,Budgets,Allowance,ReservingClient}.scala`), the step trace (`agent_messages`, written by
`automation/infra/.../agents/PostgresStepRepository.scala:97`), and the HTTP providers' tool loop
(`plugin-api/.../AiProvider.scala:41`, `AiTurn.Request` with `tools`, `maxIterations`: `AiTurn.scala:33–42`).

It does not have:

- a run target for a conversation: `WorkflowDefinition.Target` is `Source | Article | Goal | Manager`
  (`A/workflows/WorkflowDefinition.scala:36–40`);
- a read-only role type;
- a creator surface for chat: `Creator.Surface` has no `Chat`;
- any catalogue or media agent tool;
- a stored copy of tool activity that outlives run retention: `agent_messages` is pruned by `created_at`
  (`PostgresStepRepository.scala:22`).

### 3.2 Corrections to the design

1. **Conversation records must not depend on run retention.** The design leaves tool calls in `agent_messages`.
   That table is pruned, so an old conversation would lose its tool rows and the evidence for its citation check.
   - **Fix:** `chat_turns` gains `activity jsonb`, a list of `{tool, input summary ≤ 200 chars, refs returned,
     characters}` per call, and `returned_refs text[]`. Both are written when the turn settles.
   - The live event stream still reads the trace while the run is alive.
   - **Law:** `Citations.check(answer, turn.returned_refs)` gives the same verdict before and after the trace is
     pruned.
2. **The run target.** Add `WorkflowDefinition.Target.Conversation` with a `RunJobs.Specification` that carries the
   conversation uid, so `chat_show` and the jobs page find the run.
3. **Creator.** Add `Creator.Surface.Chat`. #112 and #113 record their confirmed writes with it ("via = chat", as
   both issues ask).
4. **Personal-plan refusal.** See §0 item 3 and CQ11.
5. **The query role.** `chat_conversations`/`chat_turns` are marked personal, so the `sql` tool cannot read other
   people's questions (Q5 law).
6. **The citation check works the same on every runtime.** CLI runtimes reach tools through `/mcp/agent/<definition>`
   under the run token (`LentTools`), so the server sees every tool result whichever runtime runs the turn. The
   design is right to compute the returned refs server-side. It is stated here as a law: the returned-refs set is
   built from the toolbox's answers, never from the model's transcript.

### 3.3 The read-only guarantee (O3), as checks

The design's five layers stand: the `ReadOnlyDefinition` match type with a `compileErrors` test, the reads-only
contribution law, the cap by the starter's permissions, no other effects, and the injected-passage test. O3 adds two
checks that the design only implies:

- **Builtins are empty.** `AiRuntime.Step.builtins` lets a role keep a runtime's own tools ("web search for a web
  role", `plugin-api/.../AiRuntime.scala:112,125`). The chat role's `ModelStep.builtins` is `Vector.empty`, built from
  the definition and not from settings. Law: `CorpusReader`'s step request has no builtins. Test: the scripted
  executable of C6 asks for `Bash`, `Read`, `WebFetch` and `WebSearch`, and each is refused.
- **`extraArgs` cannot re-open tools.** `ClaudeCodeRuntime` appends `settings.extraArgs` after `--tools`
  (`plugins/ai-cli/.../ClaudeCodeRuntime.scala:183–194`), so a setting could pass `--tools Bash`. For a role marked
  read-only, the runtime plugins refuse extra arguments that name a tool flag (`--tools`, `--allowedTools`,
  `--mcp-config`, `--dangerously-*`; the equivalents for codex and opencode). That is a refusal with a reason, not a
  silent drop. Test per runtime plugin.

### 3.4 CQ1: where chat runs

**Options.** (a) A workflow in the engine, where a turn is a run. (b) A separate loop.

**Recommendation: (a)**, as designed. O3 makes it stronger: the engine's toolbox is the only path a model has to
tools.

- **Implementation:** `domain.automation.chat` in automation-model (`Conversation`, `Turn`, lifecycle, `Citations`,
  `ChatService` with `Implementation`/`InMemory` over `AutomationState`), `CorpusChatWorkflow` with one role and one
  step, and `Target.Conversation`.
- **Twin suite:** `ChatServiceContract` (start, ask, idempotent ask, cancel, delete, turn order, concurrent asks
  serialised by revision).

**Owner question CQ1:** "Chat as an engine workflow?" Recommended: **yes**.

### 3.5 CQ2: streaming

**Recommendation: event-level over a long-poll cursor in v1, token streaming later (C8).** The design's reasons
stand: one request path in the page (E-RAWREQ), and no new projection kind.

- **Laws:** events after cursor n arrive in order with none lost, including across a restart (the cursor is
  `(job_id, seq)` while the run lives, then the `activity` index once settled); the wait is bounded by
  `chat.events-wait`.

**Owner question CQ2:** "Event-level streaming first?" Recommended: **yes**.

### 3.6 CQ3: chat on MCP

**Recommendation: REST and CLI only.** An MCP client is itself a model with the research toolset. Each `chat_*`
operation declares `Surfaces.Only(Rest, Cli)` with that rationale.

**Owner question CQ3:** "No chat operations on MCP?" Recommended: **yes**.

### 3.7 CQ4: backups and bundles

**Recommendation: in backups, not in bundles, kept until deleted.** `chat.retention-days` is optional and defaults to
off. A conversation is one person's work, not corpus.

- **Data contribution:** tables listed and marked personal (the Q5 rule).
- **Law:** a bundle export of a home with conversations contains no `chat_*` rows.

**Owner question CQ4:** Recommended: **backups yes, bundles no**.

### 3.8 CQ5: the model's own knowledge

**Recommendation: allowed, shown apart** (`background`, labelled "not from your corpus"), as #696's wording says.

- **C7 lint:** a paragraph of `text` without a citation is flagged in the turn ("uncited") and counted in the eval.

**Owner question CQ5:** Recommended: **allowed, shown apart**.

### 3.9 CQ6: raw `sql` in the chat role

**Problem.** O3 says "read/query". This could mean "query the corpus" or the `sql` tool.

**Analysis.** `sql` reads approvals, agent state and run tables, and through `extraArgs`-free runtimes it is still
read-only. But it is the one tool whose answer has no R4 references, so a chat answer built on it cannot be
citation-checked. The four example questions need `places`, `search`, `read` and `related`.

**Recommendation: no `sql` in chat v1.** "Query" is served by `search`/`tally` with the shared filter. If the owner
meant `sql`, C3 adds it to `CorpusReader` behind the Q5 revoke rule, and answers built on it are marked "unverified
(SQL)".

**Owner question CQ6:** "By 'read/query' did you mean the search tools (recommended), or also raw SQL?"

### 3.10 CQ7: "the place we are"

**Recommendation: a picked place or the map's viewport.** No browser geolocation: a person's location would go to
the provider.

- **Law:** the context facts rendered into the first message contain only server-read fields of the chosen ref or
  box.

**Owner question CQ7:** Recommended: **picked place or viewport only**.

### 3.11 CQ8: caps, and the new CQ11: which models chat may use

**CQ8 recommendation:** `chat.turn-max-usd = 0.50`, `chat.turn-max-calls = 12` and `chat.conversation-max-usd = 5.00`,
all settings with `${?HISTMERSION_CHAT_*}`.

- On personal plans, money caps do not apply. The plan pool's windows and floors do (M9 S6), and `turn-max-calls`
  still bounds the loop.
- **Laws (pure):** a refused admission reserves nothing; settled plus reserved spend never exceeds a cap; the call
  count never exceeds `turn-max-calls`.

**CQ11 (new).** With today's chains, chat works only from loopback (§0 item 3). **Options.**

- (a) Keep the rule. Chat from a phone needs an API-key or local provider.
- (b) Let a personal plan serve chat remotely when the request comes from the owner's own key or session
  (O2/K0 make "the owner" checkable).
- (c) Relax the rule globally.

**Recommendation: (b).** The rule exists so that *others* cannot spend the owner's subscription. A chat turn
started by the owner's own principal is the owner spending it.

- **Implementation:** `PluginModelClients`' remote refusal (line 78) takes the run's starter principal. It admits
  `PersonalPlan` when the starter holds `roles.trusted` and was authenticated by key or by a proven session, never by
  network trust alone.
- **Law:** a run started by a `researcher` or `reader` key, or by anonymous, never reaches a `PersonalPlan`
  provider while the server listens remotely.

**Owner questions:** CQ8: "the caps above?" CQ11: "may your own key or session use your personal plans for chat
when the server listens beyond loopback?" Recommended: **yes** to both.

### 3.12 CQ9: chat's tools

**Recommendation: (a), after T2**, which lands in week 4 (§10). Chat's C1 starts in week 6, so the 2-day fallback is
not needed. The toolset is the T2 research toolset minus `sql` and `memory` (O3, CQ6): `search`, `tally`, `read`,
`related`, `passages`, `places`, `check`.

**Owner question CQ9:** Recommended: **after T2**.

### 3.13 CQ10: CLI runtimes' sessions

**Recommendation: a fresh invocation per turn** with the transcript (`--no-session-persistence` is already passed:
`ClaudeCodeRuntime.scala:173`).

- **Cost note:** a CLI start costs seconds per turn. The C5 budget of ≤100 ms applies to the page, not to the
  model's answer.
- A transcript longer than `chat.transcript-max-chars` is summarised server-side in a later slice.

**Owner question CQ10:** Recommended: **fresh invocation per turn**.

### 3.14 Slices and size

The design's C0–C7 stand, and C0 drops to 0 (after T2). Added: C2 gets `activity`/`returned_refs` (+0.5), C3 gets
`Target.Conversation`, `Surface.Chat` and CQ11 (+1), and C6 gets the `extraArgs` refusal (+0.5).

Total C1–C7: **22–29 lane-days**. C8 (token streaming) adds 3–4 later.

## 4. #697 Artifacts (design `../design/post-cutover.md` §3)

### 4.1 The problem and what next has

The agent makes a page from the corpus, which Histmersion stores, versions and serves in a sandbox. AQ12 is decided:
artifacts are versioned like articles. Next has the article version model and its surfaces:
`research/surface/.../articles/VersionsControllers.scala`, `research/infra/.../stored/VersionRow.scala` and
`ArticleOperations` (`research/wire/.../articles/ArticleOperations.scala`). There is no artifact code.

### 4.2 Corrections to the design

1. **"Versioned like articles" means extracting first.** Slice A0, the extraction itself, comes before A1: the
   version list, the view of one version, the comparison and the restore rule ("a restore appends") move from
   `domain.research.articles` into `domain.research.versions` (a `Versioned[K]` service part over a
   `VersionStore[K]` port). Articles use it unchanged, and their contract suite stays green. Artifacts then
   instantiate it.
   - **Law suite** `VersionLaws[K]`, run for articles and artifacts on both twins: append-only; restore(n) appends a
     copy equal to n; the list is totally ordered by `n`; who, when and why are recorded on every version.
   - Size: 2–3 lane-days. It is moved out of A1, so A1 drops to 3.
2. **O4 "no third-party tools".** The page loads only what Histmersion serves: its document, `data.js`,
   `artifact-runtime.js`, the vendored MapLibre, and the local base-map tiles. Every `allowed_hosts` entry is a
   person's explicit exception. The design's CSP already does this (`script-src 'self'`). This document adds a check:
   a law over the renderer's output says no URL in a rendered page or its stylesheet has a host outside the
   artifact's `allowed_hosts`, and A3's browser test asserts zero requests outside the ticket path and the tile
   route.
3. **The artifact maker is a role of chat's engine.** It is not a new loop. Chat's `CorpusReader` stays strictly
   read-only. When the person asks for a page, the conversation's next turn runs `ArtifactMaker`, a second
   definition with the T2 reads plus the three artifact tools, under `artifacts.draft` only. So O3's "the chat model
   only reads" holds for the reading role, and the one write is visible in the definition's type. See AQ3.

### 4.3 AQ1: format in v1

**Options.** (a) Typed blocks rendered by the server, with one reviewed runtime script. (b) Free HTML/CSS/JS written
by the agent.

**Analysis.** O4 favours (a): with free HTML the agent would reach for outside libraries, which O4 rules out, or
re-implement maps by hand.

**Recommendation: (a)**, with blocks `text`, `map`, `timeline`, `gallery`, `table` and `sources`.

- **Laws:** rendering is total and sanitised (property tests over hostile Markdown); every block's refs are
  extracted; patch-then-read equals the edited document; a failed patch changes nothing.
- (b) stays the later mode A9, after the sandbox suite.

**Owner question AQ1:** Recommended: **typed blocks first**.

### 4.4 AQ2: data

**Recommendation: a snapshot per version plus a server-side refresh.** There are no live reads from the page, so
there is no second authentication path.

- **Law (A8):** a refresh with no corpus change adds no version.

**Owner question AQ2:** Recommended: **snapshot + refresh**.

### 4.5 AQ3: may the agent write artifact versions directly?

**Problem.** This is the most consequential question: an exception to "agents read; people write".

**Options.** (a) Direct writes under `artifacts.draft`, only to artifacts of this conversation, never delete,
restore, rename or set hosts. (b) Every version through an approval.

**Analysis.** O4's "versioned like articles" makes every write reversible: a restore appends. Approvals would turn
"make me a page" into two steps per edit.

**Recommendation: (a).**

- **Laws:** the union of every role's writes is `{Artifacts}`; `ArtifactMaker` can reach only `create`/`addVersion`
  (a `compileErrors` test that `ArtifactMaker` cannot hold `research.write`); `addVersion` to an artifact not created
  in this conversation, and not attached by the person in this turn, is `Refused` on both twins.

**Owner question AQ3:** "Agent writes artifact versions directly, bounded as above?" Recommended: **yes**.

### 4.6 AQ4: outside hosts and tiles

**Recommendation:** no host by default. The person allows hosts per artifact, and local tiles count as non-corpus
(they carry no corpus data). This is consistent with O4.

**Owner question AQ4:** Recommended: **per-artifact allow list, local tiles allowed**.

### 4.7 AQ5: owner area

**Recommendation: research.** It already sees library, catalogue, media and automation, so an artifact can cite any
of them with no new edge.

**Owner question AQ5:** Recommended: **research**.

### 4.8 AQ6: standalone export

**Recommendation: later (A9).**

**Owner question AQ6:** Recommended: **later**.

### 4.9 AQ7: size caps

**Recommendation:** 2 MB per version and 200 versions per artifact, as settings (`artifacts.version-max-bytes`,
`artifacts.versions-max`).

- **Law:** a version over the cap is refused before anything is stored.
- Storage figures count the tables (M8 S12).

**Owner question AQ7:** Recommended: **as proposed**.

### 4.10 AQ8: bundles

**Recommendation: yes**, carried as a union of versions by `(uid, n, sha256)`, with diverged numbers renumbered and
noted.

- **Law:** export then import into an empty home is the identity.

**Owner question AQ8:** Recommended: **yes**.

### 4.11 AQ9: hand editing by the person

**Recommendation: later.** v1 has restore. A block editor follows, and it writes through the same `addVersion`
under `artifacts.write`.

**Owner question AQ9:** Recommended: **later**.

### 4.12 AQ10: the page runtime

**Options.** (a) A new Scala.js part `artifact-runtime`. (b) A second entry point of `web`.

**Analysis.** O4's "no third-party tools" also argues for a small, separately linked script that depends only on
the vendored map facade and `boundary-dom`. Every page loads it, and its dependency set is reviewable.

**Recommendation: (a).** It needs an enforcement-only PR first, for the architecture table row and its canary.

**Owner question AQ10:** Recommended: **a new part**.

### 4.13 AQ11: deleting a cited object

**Recommendation: allowed.** The snapshot keeps what was shown, and the next refresh marks the ref gone.

- **Law (G102 suite):** a rename or delete of every referable kind leaves no dangling `artifact_refs` row.

**Owner question AQ11:** Recommended: **allowed**.

### 4.14 Slices and size

| slice | contents | lane-days |
|---|---|---:|
| A0 | version extraction (§4.2 item 1) | 2–3 |
| A1 | model and storage | 3 |
| A2 | format and renderer; `artifact-runtime` | 5 |
| A3 | serving and sandbox | 4 |
| A4 | operations and UI | 3–4 |
| A5 | the `ArtifactMaker` role and its tools | 4 |
| A6 | links and referrers | 2–3 |
| A7 | bundles | 3 |
| A8 | refresh | 2–3 |

Total A0–A8: **28–32 lane-days**. A9 adds 3–4 later. Risk: **H**. The sandbox behaviour of opaque origins and the
CSP `sandbox` header is load-bearing, so A3 runs its suite on Chromium, and on WebKit and Firefox before A9.

## 5. #112 Research assistant in the app

**Problem.** The person asks about progress ("where does goal X stand", "what waits for me", "why is this job
stuck") and asks for new work (a goal, a task, an acquisition). Every write is confirmed and attributed
(via = chat).

**What next/m9 has.**

- The reads exist as operations: goals (`GoalOperations`), runs and approvals (M9 S9: `start_run`, `run_status`,
  `list_approvals`, `approval_digest`), jobs, the work lists (`QueueOperations`) and acquisition
  (`AcquisitionOperations.Add`, `.State`).
- The "why" answers come with T2's #121/#124/#128.
- There is no path from a model's suggestion to a person's confirmed write.

**Options for the confirmed write.**

- (a) **A chat-local proposed call.** The role has propose tools (`propose_goal`, `propose_task`,
  `propose_acquisition`, `propose_goal_link`). Each validates its input by calling the operation's parser with no
  effect and stores a `PendingCall {operation, typed input, summary}` on the turn. The person confirms with
  `chat_confirm {conversation, turn, call, revision}`. That runs the operation through `Handlers.answerFrom` under
  the **confirming person's** principal, with `Creator.Manual(Known(Chat))`.
- (b) Reuse M9 approvals (`ProposalEffect`). Approvals carry digests, goal scope and autopilot semantics built for
  unattended runs. A chat confirmation is synchronous and belongs to the turn.
- (c) The model holds a write grant behind MRTR. That breaks "agents read; people write" and the O3 spirit.

**Recommendation: (a).** The model never holds a write grant: the person's confirmation *is* the write, so the
existing law ("no role's writes reach beyond `Artifacts`") stays true unchanged.

- **v1 allowlist** (additive only): create goal, add task or log item, add acquisition, link goal. No patch, replace,
  delete or settings.
- **Storage:** `chat_turns.pending jsonb` (a list of calls with state `pending | confirmed | declined | expired`),
  with no new table.
- **Operations** (REST and CLI): `chat_confirm` and `chat_decline`, with permission taken from the proposed
  operation's `Requires` (checked at confirm time against the confirmer).
- **Web:** a confirm card per pending call showing the exact input, with Confirm and Decline buttons
  (`Allowed[P]`).
- **CLI:** `histmersion chat` prints the card and asks through the Console.
- **Laws:**
  - a pending call never writes;
  - confirm writes exactly once (idempotent on retry);
  - a confirm by a principal without the operation's permission is `Forbidden` and writes nothing;
  - a stale revision is refused;
  - the recorded creator is `Manual(Chat)` with the confirmer's principal;
  - the propose tool's dry validation equals the operation's own parse (same refusals).
- **Twins:** the `ChatServiceContract` grows these cases.
- **Knowledge without stale copies** (the issue's last constraint): the role's prompt names no vocabulary. The
  statuses, the writing guide and the goal fields come from `read`/`tally` answers and from the operations'
  generated descriptions.

**Slices** (after C1–C4 and T2):

| slice | contents | lane-days |
|---|---|---:|
| R1 | pending calls, confirm and decline | 4 |
| R2 | the assistant role with progress reads (runs, approvals, jobs, why) | 3–4 |
| R3 | the propose tools for the allowlist | 3 |
| R4 | web and CLI confirm UI | 3–4 |
| R5 | acceptance: the issue's three "done when" items, browser and CLI tests | 2 |

Total **15–17 lane-days**. Risk: M.

**Owner questions.**

- **RQ1:** "Confirmed writes as chat-local pending calls run under your principal (not approvals)?" Recommended:
  **yes**.
- **RQ2:** "v1 writes: create goal, add task, add acquisition, link goal — additive only?" Recommended: **yes**.
- **RQ3:** "One confirmation per write, no 'confirm all'?" Recommended: **one per write in v1**.

## 6. #113 Admin assistant in the app

**Problem.** Explain settings, diagnose failures, and retry or cancel jobs, with confirmation. It is only for the
owner and admins, and it never reveals secrets.

**What next has.**

- **Reads:** `SettingsOperations.Read`, `LogOperations.Events`, `InstanceOperations.Health`, `AboutOperations`,
  `JobsOperations.Show`, `PluginsOperations.List`, `ModelOperations.Doctor` (Appendix A of the design).
- **Writes:** `SettingsOperations.Save`, `JobsOperations` cancel, pause and resume, and `BackupOperations`.
- **Not operations:** relinking plugins is a local process (`bin/histmersion-relink`), so the assistant cannot
  reach it.

**Recommendation.** A third role on chat's engine, `AdminAssistant`, reusing #112's pending-call mechanism
unchanged.

- **Listing:** offered only when the starter holds `settings.write`. This follows from K0: a `researcher` or
  `reader` key never sees it.
- **Reads:** the admin reads, with `settings` answers rendering secret values as `set`/`not set`.
  - Law: no admin tool answer contains a secret's text. It is a property test over settings with generated secrets,
    run through every admin read's Markdown.
- **v1 allowlist of confirmed actions:** set a setting (non-secret keys only; a secret is refused with "set it with
  `histmersion config set --secret`"), cancel, pause, resume or retry a job or run, and start a backup.
- Out of v1: relinking plugins (it is not an operation), restore, vacuum and merge apply (each is destructive or long
  running).
- **Laws:** as #112's, plus the secret law, and a setting write through chat equals `config set` in effect and
  creator, with `via = chat`.

**Slices** (after #112's R1):

| slice | contents | lane-days |
|---|---|---:|
| D1 | the role and the secret-safe reads | 3 |
| D2 | confirmed actions on the allowlist | 3 |
| D3 | "diagnose a failed job" acceptance, using #65's log follow-ups when landed | 2–3 |
| D4 | UI listing rule and docs | 1–2 |

Total **9–11 lane-days**. Risk: M.

**Owner questions.**

- **DQ1:** "Admin assistant only for principals with `settings.write`?" Recommended: **yes**.
- **DQ2:** "v1 actions: non-secret settings, job and run controls, backup. Not restore, vacuum, merge or relink?"
  Recommended: **yes**.

## 7. #114 Development context in the repo; research sessions use the app only

**Problem, re-scoped.** The issue assumed a separate research workspace that held development context. Since
2026-12-11 the opposite holds (§0 item 2):

- research sessions run in this repository;
- `.claude/skills` links all 18 research skills beside the 49 dev skills;
- the user-facing plugin ships a dev skill (`plugin/skills/histmersion-dev`);
- the session's MCP has the full admin surface twice (`histmersion` and `hist-db`).

So the split is still wanted, and its direction is inverted: move research *out* of the repo session.

**Options.**

- (a) **A research workspace that is only an install of the product.** A directory (outside `~/Documents`, which is
  off-limits) whose `.claude/settings.json` enables the published Histmersion plugin
  (`.claude-plugin/marketplace.json`). Its `.mcp.json` points at `/mcp` with the K0 `research` key, and its
  `CLAUDE.md` says only how to use Histmersion and where the user guide is. The repo's `.claude/skills` drops the 18
  research links, and `histmersion-dev` leaves `plugin/skills` (it moves to `docs/contributing/`).
- (b) Keep one workspace and separate by convention. This is what #114 rejects.

**Recommendation: (a), done at T5**, when the skills are rewritten for the new tools anyway (roadmap §10).

- **Checks:**
  - `PluginTreeSuite` gains "no skill in `plugin/skills` is a dev skill": no reference to sbt, `modules/`, the
    `rewrite/` tree or `docs/contributing/`, as a grep law;
  - "`.claude/skills` links no `plugin/skills/*`";
  - "the research workspace's settings enable no dev plugin" (metals, sbt, cellar), checked by a small script in
    `tools/` that reads its settings.
- **Size:** 3–5 lane-days. **Order:** with T5. **Risk:** L.

**Owner questions.**

- **WQ1:** "Where should the research workspace live?" Recommended: `~/Workspaces/histmersion-research`.
- **WQ2:** "Its MCP gets the `research` key (no admin), and admin work happens in this repo's sessions or the web UI?"
  Recommended: **yes**.

## 8. #82 Local models: a measured trial on the extractor role

**Problem.** Run a role on the user's own machine with no third-party account. M1 is the extractor role, compared by
its quote-check pass rate. M2 (local embeddings, then a citation-intent classifier) is later.

**What next has.** The `ai-local` provider over an OpenAI-compatible `/v1`
(`plugins/ai-http/.../LocalPlugin.scala`, through `ChatProvider`), with `Tools`, `StructuredOutput`,
`IterationMarkers` and `VerbatimFailures` (`AiHttpPlugin.scala:24–27`). It has never been tested against a real
server (the issue).

**llama.cpp's `llama-server` versus Laya.**

- `llama-server` is MIT and one binary on macOS, Linux and Windows. It runs GGUF models with an OpenAI-compatible
  `/v1/chat/completions`, and it is what `ai-local` speaks.
- Laya, as published, is a *decision model* from ConvAI Innovations, served on its own `/v1/systemone` endpoint
  ([innfactory](https://innfactory.ai/en/ai-models/laya/), [llmconfigurator](https://llmconfigurator.com/en/models/laya)).
  It is neither a general chat model nor an OpenAI-compatible server, and its Apache-2.0 claim is only second-hand
  (no licence file read).
- So it is not an alternative to `llama-server` for this trial.

**Recommendation.**

- **L1 (2–3 days).** A live `ai-local` suite against `llama-server`: one tool call and one structured answer. It is
  manual or nightly, never in CI (it needs the binary and weights), and gated on `HISTMERSION_TEST_LLAMA_URL` with a
  visible skip.
- **L2 (3–5 days).** The trial: the extractor role on 30–50 sources from a restored `*_test` copy, through T0's
  harness (and #48's replay if it lands first). It runs two model sizes of one family with a free licence, at the
  same quantisation. It records pass rate, time and peak memory per source, with the model and quantisation used.
- **The ADR** decides the extractor's chain.
- **M2** gets its own issue after the ADR.

**Size** 5–8 lane-days. **Order:** after T0, on lane D for L1 (no JVM except the suite run) and lane B or C for L2.
**Risk:** M (results depend on the hardware).

**Owner questions.**

- **LQ1:** "Drop Laya: it is a decision model, not a chat server?" Recommended: **yes**.
- **LQ2:** "Which hardware and memory ceiling should the trial target (this Mac's free RAM while other lanes run)?"
  This needs the owner's figure.
- **LQ3:** "Which model family?" Recommended: the agent proposes two sizes of one openly licensed instruct family
  that fits LQ2 and records why. The owner approves before L2 runs.

## 9. #75 Mistral Vibe as an AI provider

**What it is.** Mistral's coding-agent CLI, Apache-2.0
([github](https://github.com/mistralai/mistral-vibe), [docs](https://docs.mistral.ai/vibe/code/cli/)).

- **Non-interactive:** `--prompt` or piped input, which auto-approves by default.
- **Output:** `--output text|json|streaming`, where streaming is NDJSON per message.
- **Limits:** `--max-turns`, and `--max-price` (a cost cap whose strictness sources disagree on).
- **Tools:** `--enabled-tools`, which in programmatic mode disables every other tool.
- **MCP:** servers in `~/.vibe/config.toml`, including `streamable-http`.
- **Authentication:** a browser sign-in to a Mistral account, or `MISTRAL_API_KEY`. The docs say the key works "in
  Free mode, with a paid plan, or with pay-as-you-go"
  ([API keys](https://docs.mistral.ai/vibe/code/cli/api-keys-profiles)).

**The no-paid-third-party rule.** A free tier on the user's own account passes the rule ("keyless first, free keys
optional"). It is off by default, as the issue says.

**Fit with the runtime SPI** (`AiRuntime`, the shape of `ai-claude-code`):

- the step's tools map to `--enabled-tools` with exactly the offered MCP tools;
- the MCP server is the step's `/mcp/agent/<definition>` with the run token;
- the answer schema goes into the prompt, because Vibe has no `--json-schema` flag;
- the stream is parsed from `--output streaming`.

**To verify in slice V0** (each is a pass/fail before writing the plugin):

1. Can an MCP server entry carry an `Authorization` header? The run token must not go on the command line.
2. Is there a config-home override (an env variable or flag), so the plugin never reads or writes the user's
   `~/.vibe`? `ClaudeCodeSettings.configDir` is the precedent.
3. Does `--enabled-tools` in programmatic mode refuse built-ins (O3's read-only law needs it)?
4. Does a rate-limit answer surface in the stream, for `AiFailure.Limited`?

If item 1 or 2 fails, the plugin is not built and the issue records why.

**Size:** V0 is 0.5–1 day, and the plugin with the ai-opencode suite and its docs page is 3–4. **Order:** a lane-D
investigation in weeks 1–3 (V0 needs no JVM), and the plugin in any sbt lane after M9 S5. **Risk:** L.

**Owner question VQ1:** "Build it if V0's four checks pass, with the free tier counting as allowed?" Recommended:
**yes**.

## 10. Implementation order

Lane B (sbt) carries the agent surfaces. Lane D (no JVM) takes the investigations. Every lane keeps the first two
days of week 1 for fix-forward (roadmap §12).

| week | lane B (sbt) | lane D (no JVM) or a spare sbt slot |
|---|---|---|
| 1 | fix-forward; **K0** keys with roles (3–4) | **V0** Vibe checks (§9); **L1** prepared: `llama-server` set up, suite written |
| 2 | **T0** eval set and baseline (2.5–5); **T1** start | — |
| 3 | **T1** finish (5 total) | L1 live run (needs the JVM for the suite run: spare slot) |
| 4 | **T2** research toolset (5–7.5), folds #140 | — |
| 5 | T2 finish; **T3** curation with Q3's guard | **L2** trial on the extractor (needs T0 harness; spare slot) |
| 6 | **T3** finish; **T4** (2.5–5) | #82 ADR |
| 7 | **T5** instructions and docs (2.5) + **#114** (3–5) | #75 plugin in a spare sbt slot (3–4) |
| 8–12 | chat **C1–C7** (22–29) | — |
| 13–14 | #112 **R1–R5** (15–17), R1 can start beside C5 | — |
| 15–20 | artifacts **A0–A8** (28–32): A0 can start beside chat (it touches only research) | Playwright harness ready (M10 Q1) before A3 |
| 21–22 | #113 **D1–D4** (9–11) | — |
| later | C8 token streaming (3–4), A9 free HTML and export (3–4), #82 M2 | — |

**Why this order:**

- K0 first, because Q2's listing, Q3's guard and Q9's attribution build on a principal per key.
- T2 before chat, because chat's tools are T2's, and the R4 references feed the citation check.
- #114 at T5, because the skills are rewritten once.
- #112 before artifacts. It reuses chat's engine with less risk (no browser sandbox), and it delivers the
  confirmation mechanism #113 needs.
- Artifacts after chat C1–C4, as designed.
- #113 last, since it depends on #112's R1 and on #65.

**Theme total:** K0 3–4, MCP T0–T5 23–30, chat 22–29, artifacts 28–32, #112 15–17, #113 9–11, #114 3–5, #82 5–8,
#75 4–5. That is **112–141 lane-days**, plus the later C8, A9 and M2. It is below the roadmap's 135–175 because the
C0 fallback is dropped and the assistant estimates are now sliced.

## 11. Every owner question, with the recommended answer

| # | question | recommended |
|---|---|---|
| K-Q1 | Every MCP and REST bearer needs a key even from a trusted network; the web page on loopback still needs no sign-in? | yes |
| K-Q2 | Three roles: `trusted` (owner), `researcher` (reads + corpus writes, no settings/backup/lint-fix), `reader`; `.mcp.json` gets a `researcher` key? | yes |
| Q2 | Toolsets by URL path, filtered by the key's role; `/mcp` = research + curation + acquisition? | yes |
| Q3 | Interactive sessions write directly under the non-admin key; replace/remove/rename need the revision and a server-side confirmation when the client supports it? | yes |
| Q4 | Markdown answers, structured refusals; JSON output only when a consumer needs it? | yes |
| Q5 | Keep `sql` for interactive sessions and the three review roles, personal and conversation tables revoked by rule? | yes |
| Q6 | Verb-first names (R3)? | yes |
| Q7 | The CLI stays one command per operation (gains only the batched forms and `resolve`)? | yes |
| Q8 | Batched reads as operation changes? | yes |
| Q9 | Creator from the key + the client's declared identity, no per-call `createdBy`? | yes |
| CQ1 | Chat as an engine workflow? | yes |
| CQ2 | Event-level streaming first, token streaming later? | yes |
| CQ3 | Chat on REST and CLI only? | yes |
| CQ4 | Conversations in backups, not bundles, kept until deleted? | yes |
| CQ5 | The model's own knowledge allowed, shown apart? | yes |
| CQ6 | "Read/query" means the search tools, not raw SQL? | yes, no SQL in chat v1 |
| CQ7 | A picked place or viewport, no geolocation? | yes |
| CQ8 | Caps 0.50 USD / 12 calls per turn, 5 USD per conversation, as settings? | yes |
| CQ9 | Chat after T2, on its research toolset? | yes |
| CQ10 | A fresh CLI invocation per turn? | yes |
| CQ11 | Your own key or session may use your personal plans for chat while the server listens beyond loopback; other keys never? | yes |
| AQ1 | Typed blocks first, free HTML later? | yes |
| AQ2 | Snapshot per version + refresh, no live reads? | yes |
| AQ3 | The agent writes artifact versions directly, only to its conversation's artifacts, never deletes? | yes |
| AQ4 | No outside host by default, allowed per artifact; local tiles allowed? | yes |
| AQ5 | Owner area research? | yes |
| AQ6 | Standalone export later? | later |
| AQ7 | 2 MB per version, 200 versions, as settings? | yes |
| AQ8 | Bundles carry artifacts as a union of versions? | yes |
| AQ9 | Hand editing later? | later |
| AQ10 | A new Scala.js part `artifact-runtime`? | yes |
| AQ11 | Deleting a cited object is allowed; the page marks it gone? | yes |
| RQ1 | #112's writes as chat-local pending calls run under the confirmer's principal, not approvals? | yes |
| RQ2 | #112 v1 writes: create goal, add task, add acquisition, link goal (additive only)? | yes |
| RQ3 | One confirmation per write in v1? | yes |
| DQ1 | #113 only for principals with `settings.write`? | yes |
| DQ2 | #113 v1 actions: non-secret settings, job and run controls, backup; not restore, vacuum, merge or relink? | yes |
| WQ1 | Research workspace at `~/Workspaces/histmersion-research`, holding only the product plugin and MCP? | yes (or the owner's path) |
| WQ2 | Its MCP uses the `researcher` key; admin work in the repo or the web UI? | yes |
| LQ1 | Drop Laya from #82? | yes |
| LQ2 | The memory ceiling for the local trial | owner's figure |
| LQ3 | Two sizes of one openly licensed instruct family, proposed by the lane, approved by you before L2? | yes |
| VQ1 | Build Vibe if V0's four checks pass; its free tier counts as allowed? | yes |

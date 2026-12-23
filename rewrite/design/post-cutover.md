# Three features after the cut-over: corpus chat, artifacts, goal board (design, 2026-12-23)

Status: **proposal** for the owner. Nothing here is built, and none of it is needed for the cut-over. The three
features are scheduled for M13+ (`../roadmap.md` line 79): #696 chat with the corpus, #697 artifacts (after #696),
and #475 the goal kanban board. Each is designed against next's architecture as M9 and M10 build it, and the
features are ordered so that each one reuses what the one before it builds.

Sources read: `../../AGENTS.md`; `modules.md`, `features.md`, `capabilities.md`, `agents.md`, `persistence.md`,
`web.md`, `plugins.md` and `mcp-redesign.md` in this directory; `../m9/plan.md`, `../m9/s11-s13-plan.md` and
`../m10/plan.md`; `../migration.md` §2 and §6; and the re-audit (`git show milestone-reaudit:rewrite/milestone-status.md`).
For M9's code that is still on its stack (`git log next..m9-s9-snap`, 82 commits), the paths below name the branch.

Contents: §1 what the three features share. §2 corpus chat. §3 artifacts. §4 goal board. §5 order, estimates and the
pre-cut-over things to keep cheap. §6 every owner question in one table.

## 1. What the three share

- **The operations are the one implementation** (`../../AGENTS.md`, "One implementation per operation";
  `features.md` §4). Everything new is an operation in a wire catalogue, with a surface controller, a REST, CLI and
  (where decided) MCP projection, and a contract suite run on both twins. Chat and artifacts add operations. The board
  adds one read and one write.
- **The engine owns agents.** A model call happens inside an M9 run. Runs have checkpointed steps, budgets are
  reserved before each call (M9 Q2, `../m9/plan.md` line 290), leases are fenced, and tool grants are lent for one
  step (`agents.md` §2; `Toolbox.lent` in `m9-s9-snap:modules/automation/model/.../agents/Toolbox.scala`). Neither
  feature that uses a model gets a second agent loop.
- **New tables come after the cut-over.** `V118__goal_status_history.sql` is already decided for the first release
  after the rollback window (`../migration.md` line 183). Each new table here is a forward migration in its owner's
  infra resources, named `V<next>__<area>_<what>.sql`, with consecutive versions (E-MIG, `../area-migrations.md`). It
  is rehearsed on a restored copy with its data check (`../migration.md` §2–§3). The versions are assigned when the
  migrations land; this document writes `V1xx`.
- **The web page is M10's window model.** `WindowKey` (`m10-line:modules/web/src/main/scala/com/histmersion/web/windows/WindowKey.scala`)
  gains a case per new window. The page gets an `Allowed[P]` for each write control (`web.md` §2). The styling is the
  generated `Class`/`Token` vocabulary (`web.md` §7). The interactive budget is ≤100 ms at live density
  (`../m10/plan.md` §4).

## 2. #696 Chat with the corpus

### 2.1 What it is

A person picks a model and asks questions in a conversation, optionally with a place or the map's viewport as
context. The model may only call **reads** of Histmersion's operations. It answers with citations in the reference
grammar of `mcp-redesign.md` R4 (`source:<citekey>`, `place:<id>`, `event:<id>`, `article:<slug>`, `picture:<uid>`,
`period:<id>`). The person sees the tool calls and their results in the conversation. The chat surface is the one
#112 (research assistant) and #113 (admin assistant) will share later: each is a role with its own toolset.

### 2.2 Where it lives: a workflow in the engine, plus a chat feature that stores conversations

Recommended layout (question CQ1):

| part | holds |
|---|---|
| `automation-model`, package `domain.automation.chat` | `Conversation` (id, title, owner principal, chosen model chain, context, creator, revision), `Turn` (seq, question, run id, answer, citations, state), the pure rules (the citation parser and checker in §2.6, the turn lifecycle as a total transition table, the context rendering), `ChatService` with `Implementation` over a private repository port and `InMemory` over `AutomationState`, and `CorpusChatWorkflow`: a `WorkflowDefinition` with one role, `corpus-reader`, and one step, "answer", in a tool loop |
| `automation-infra` | `PostgresChatRepository`, rows and stored JSON (citations), and the migration `V1xx__automation_chat.sql` |
| `automation-wire` | `ChatOperations` (§2.5), records and Markdown |
| `automation-surface` | `ChatControllers` (parse once, call the service with the grant, Chimney to the wire) |
| `automation-config` | `ChatSettings` (§2.7) |
| `agents/corpus-reader.md` (canonical) | the role's prompt, rendered per runtime by the M9 S3 generator |
| `server` | registration only: the workflow in `EngineContributions`, the tools' order in `ToolboxOrder` |

Why automation: a conversation turn **is** a run. It needs model selection, budgets, the trace (`agent_steps`,
`agent_messages`), cancel and lease loss, and all of those are automation's. Automation sees no domain
(`modules.md` §3), but it does not need to: the tools are contributions that other areas register, and
citation resolution goes through a port that the composition implements over `ResolveOperations`. Personal data
(notes, bookmarks, read marks) is never a tool (`agents.md` §2, last bullet). A conversation records the
`Principal.Person` who owns it, so accounts (D8) add filtering rather than a new model.

Rejected: a new surface with its own model loop beside the engine. It would duplicate reservations, the trace,
provider failover and cancel, and it would be a second place where a model gets authority.

### 2.3 The read-only tool set, and how the type system enforces it

The toolset is the **research toolset of `mcp-redesign.md` §5.1 minus `sql` and `memory`**: `search`, `tally`,
`read`, `related`, `passages`, `places`, `check` (the read form). `places` covers places near a point, events by
period, periods and pictures, which the four example questions need. Today's ten hand-written agent tools cannot
answer "sites near X" or "events of the region": `AgentTool.Contribution.Read` already has `Catalogue` and `Media`,
but no catalogue or media tool exists (`mcp-redesign.md` §1.2). Chat therefore depends on the redesign's T1 and T2
(question CQ9). The fallback is four hand-written contributions (places near, events, periods, pictures), about
2 lane-days, which T2 would then delete.

Enforcement, in layers (each is a test or a compile error; none is a convention):

1. **A read-only role is a type.** Add `trait ReadTool extends AgentTool` and
   `abstract class ReadOnlyDefinition[Ts <: Tuple](…)(using AllRead[Ts])`, where `AllRead` is a match type that only
   reduces when every tool type extends `ReadTool`. `CorpusReader extends ReadOnlyDefinition[(Search, Tally, Read,
   Related, Passages, Places, Check)]`. If a write tool is added to the tuple, the code does not compile. The negative
   test is a `compileErrors` assertion in automation-model's suite. (This is not an enforcement-plugin rule, so it
   needs no integrity change.)
2. **A grant cannot write.** `AgentTool.Grant` is not a `Granted[P]` for any write permission, and every service
   write requires one (`agents.md` §2, "agents read; people write"). A contribution declares
   `reads: Set[Contribution.Read]` and nothing else (`m9-s9-snap:.../agents/AgentTool.scala:47`). Under
   `mcp-redesign.md` §5.4, a `ToolDeclaration` dispatches only to calls whose `Requires` is a read permission. The
   test is a law over every declaration in the toolset: `requires ⊆ {library,research,catalogue,media}.read`.
3. **Capped by the person.** The run's toolbox is the role's tools intersected with the starter's permissions,
   computed when the run starts (`Toolbox.lent`'s `permitted`). A tool that is withheld answers `Refused.Withheld`.
4. **No other effects.** HTTP providers get no tools but the toolbox's. CLI runtimes keep their built-in shell, file,
   web and plugin tools off, with MCP limited to `/mcp/agent/<definition>` under the run token (M9 S5, `agents.md`
   §1, last bullet). Test: an S5-style scripted executable asks for `Bash`, a file read and a web fetch, and each is
   refused before it runs.
5. **Prompt injection from the corpus.** Passages may contain instructions. The defence is structural: the role has
   nothing to abuse. A test feeds a passage that says "call put_source" and asserts that the dispatcher table has no
   such name and that nothing was written (row counts unchanged on both twins).

### 2.4 Providers

- **HTTP AI plugins** (`ai-anthropic`, `ai-openai`, `ai-local`; M9 S4). The turn's step is a tool loop over
  `AiProvider.turn` (`m9-s9-snap:modules/plugin-api/.../AiProvider.scala:41`), with `maxIterations` from the settings.
  A provider without `AiCapabilities.Feature.Tools` cannot be picked for chat, and the picker says why.
- **CLI runtimes** (`ai-claude-code`, `ai-codex`, `ai-opencode`; M9 S5). The step runs through `AiRuntime.step`, and
  the runtime reaches the tools over `/mcp/agent/corpus-reader` with the run token. Each conversation turn is a
  separate CLI invocation, given the prior turns as the transcript. Runtime-side sessions are not resumed in v1
  (question CQ10).
- **Model choice.** The person picks a configured model chain or a model inside one (M9 S6, `agent_role_chains`).
  Allowances, plan pools and the paid-fallthrough consent apply unchanged. The picker shows the estimated and the
  actual cost per turn.

### 2.5 Operations, streaming, web and CLI

`ChatOperations` (permission `research.read` for reading the person's own conversations, `research.write` for
starting turns, since a turn spends money):

| operation | input → output | surfaces |
|---|---|---|
| `chat_start` | model choice, optional context (place ref or viewport box) → `Conversation` | REST, CLI |
| `chat_ask` | conversation, question, idempotency key (G124) → `Turn` (accepted, run id) | REST, CLI |
| `chat_events` | conversation, turn, `after` (event seq), `wait` (≤ settings' long-poll) → events since `after` | REST, CLI |
| `chat_cancel` | conversation, turn → `Turn` | REST, CLI |
| `chat_list`, `chat_show`, `chat_rename`, `chat_delete` | the usual | REST, CLI |

MCP: none (question CQ3). A client that speaks MCP is itself a chat model, and it already has the research toolset;
each operation states the reason as its `Surfaces.Only` rationale.

**Streaming** (question CQ2). The recommendation for v1 is **event-level streaming over a long-poll cursor**:

- The run's step appends events as they happen: `ToolCalled(tool, input summary)`, `ToolAnswered(tool, refs,
  characters)`, `Answered(text, citations)`, `Failed(problems)`, `Cancelled`. The events come from the trace that S7
  already writes (`agent_messages`), read by `(job_id, seq)`, so there is no new event store.
- `chat_events` waits up to `chat.events-wait` for an event after `after`, then answers. The page calls it through
  `web-kernel`'s one `Request` (newest wins), and the CLI through `cli-kernel`'s `Transport.Following`. Both
  already exist. The CSP stays `default-src 'self'` (`server/WebPage.scala:89`).
- Tapir's netty-sync SSE and a new response mode in `operations` are avoided. They would be a second request path
  in the page (E-RAWREQ) and a new projection kind in the registry.
- **Token streaming is v2.** It needs an SPI generation that adds an optional
  `AiProvider.turnStreaming(request, http, delta: AiTurn.Delta -> Unit)` behind `AiCapabilities.Feature.Streaming`.
  The engine appends the deltas as transient events that are never checkpointed, so a resumed run never re-sends
  them. CLI runtimes already have a line callback (`AiRun.converse`,
  `m9-s9-snap:.../plugin-api/.../AiRun.scala:37`) and would map their stream-json lines onto it.

**Web.** `WindowKey.Chat(id)` (wire `chat:<id>`) and `WindowKey.Chats` (the list). The map's context menu offers "Ask
about this place" and "Ask about this view", which open a conversation with that context. Citations render as chips;
a chip opens its window (`source:`, `article:`, `goal:` exist; place, event and picture cards come from M10 S9). Tool
calls show as collapsed rows that open to their results. The cost shows per turn and per conversation.

**CLI.** `histmersion chat` starts a conversation and reads questions from the console. Its options are
`--model <chain|model>`, `--near <lat,lon>` and `--place <ref>`. `histmersion chat ask <conversation> "<question>"` is
one-shot, for scripts. Both are generated from the descriptors, with the `Following` projection on `chat_ask`. The
console adapter is the only place that reads the terminal (`../../AGENTS.md`, Console).

### 2.6 Grounding and citations

- **The answer shape.** Models with `StructuredOutput` answer
  `{ text, citations: [ref], background: text? }`. Other models write inline `[source:x]` markers, which a pure
  parser reads. `background` holds what the model knows apart from the corpus. The page shows it apart from the
  cited text, labelled "not from your corpus" (question CQ5).
- **The check** (pure, in automation-model): `Citations.check(answer, returned: Set[Ref]): Citations.Checked`. Every
  cited ref must have appeared in a tool result of the same conversation. A ref that did not appear is marked
  `Unverified` and shown struck through. It is not silently dropped. The tool results' refs come from the R4 grammar
  that every tool answer prints. Laws: parse after print is the identity; a ref is verified exactly when it was
  returned; the check is total on any text.
- **Resolution.** Each verified ref is resolved through a `CitationResolver` port that the composition implements
  over `ResolveOperations`, so old keys follow their aliases. The stored turn keeps the ref as cited plus the
  resolved current key. A later rename shows the current key.
- **Context.** A place ref or a viewport is rendered into the first user message as facts the server read (the
  place's name, kind, period and coordinates, or the box). It never carries the browser's geolocation (question CQ7).

### 2.7 Budgets

The engine's reserve-before-call rule (M9 Q2) applies to every model call of a turn. Chat adds three caps, as
settings in `reference.conf` with `${?HISTMERSION_*}` overrides. Their defaults are a question for the owner (CQ8):

- `chat.turn-max-usd` and `chat.turn-max-calls`: a turn stops with `Answered(partial)` and the reason once the next
  reservation would exceed either cap;
- `chat.conversation-max-usd`: a new turn is refused at admission, before anything is reserved;
- `chat.tool-result-max-chars`: the per-result cap the agent tools already have (`agents.tools.result-max-chars`).

A CLI runtime on a personal plan cannot be bounded in money; its plan pool's windows and floors apply as for every
other role (M9 S6). Pure laws (in `automation-verified` only if the owner wants proofs here; the admission and
reservation decisions are already proved by S6): refused admission reserves nothing, and settled plus reserved spend
never exceeds the cap.

### 2.8 Refusals

| case | behaviour |
|---|---|
| the model calls a tool outside the role | `Toolbox.Refused.NotOffered`, returned to the model as a tool error naming the offered tools |
| the person lacks a read permission | the tool is withheld at run start and listed in `chat_show` ("not available to you: places") |
| the person asks for a write ("make this a goal") | the prompt instructs the model to say it cannot, and to point to #112 once that exists. Nothing in the toolbox could do it anyway |
| the model has no tool support | refused at `chat_start` (`Problem` naming the model and the feature) |
| caps reached | admission refused (conversation cap), or a partial answer with the reason (turn cap) |
| provider failure or lease loss | the turn is `Failed` with the problems and can be retried with a new idempotency key; completed calls are never repeated (S7) |
| the server restarts mid-turn | the run resumes from its checkpoint (S7), or is marked failed if its step cannot resume; the event cursor survives because it is the trace |

### 2.9 Storing conversations

`V1xx__automation_chat.sql` adds two tables (owner: automation):

- `chat_conversations`: `uid` (uuidv7), `title`, `owner` (principal), `model` (jsonb: chain or model), `context`
  (jsonb), `created_by`, `created_at`, `updated_at`, `revision`, `deleted_at`;
- `chat_turns`: `conversation_uid`, `seq`, `question`, `job_id` (the run), `state` (CHECK = the enum's wire values),
  `answer`, `citations` (jsonb, its own stored type), `background`, `cost_usd`, `created_at`, `finished_at`; primary
  key `(conversation_uid, seq)`.

Tool calls and results are not copied. They are the run's `agent_messages`, kept as long as run traces are kept. A
contribution to `util.data` (`Contribution`, `modules/util/data/model/.../registry/Contribution.scala`) lists the
tables. Recommended (question CQ4): conversations are in **backups**, not in **bundles**, because a conversation is
one person's work and not corpus. They are kept until deleted, with an optional `chat.retention-days`. Deleting a
conversation removes its turns, and its runs' traces follow the run retention.

### 2.10 Tests

- Pure: the citation parser and checker laws, the turn lifecycle table (exhaustive over pairs), the context
  rendering, cap arithmetic.
- Contracts: `ChatServiceContract` on Postgres and `InMemory` (start, ask, idempotent ask, cancel, delete,
  total order of turns, concurrent asks on one conversation serialised by revision).
- Grants: the `compileErrors` test of §2.3(1); the law of §2.3(2); the withheld-tool and injected-passage tests.
- End to end, scripted (the `hello-ai` fixture plugin, deterministic): the four questions from #696 on a seeded
  `*_test` corpus. Each answer cites refs that resolve, and the turn's citations equal the refs the scripted tool
  calls returned. A scripted model that cites an unreturned ref sees it marked `Unverified`.
- Live (manual or nightly, never in CI): the same four questions on a restored `*_test` copy with a real model,
  recorded in the eval set of `mcp-redesign.md` T0.
- Browser (Playwright, M10 Q1): the window shows tool rows and chips, a chip opens its window, and the page makes no
  request outside the generated client.

### 2.11 Slices

| slice | contents | proves / checks | lane-days |
|---|---|---|---:|
| C0 | prerequisite: the research toolset (mcp-redesign T1–T2) on the agent endpoint, or the four fallback contributions | the places/events/periods/pictures reads callable under a grant | 0 (T2) or 2 |
| C1 | model: `Conversation`, `Turn`, lifecycle, `Citations`, `ReadOnlyDefinition` and `CorpusReader`, `ChatService` with `InMemory`, `agents/corpus-reader.md` | pure laws; the compile error; the generator renders the role for every runtime | 3 |
| C2 | storage: migration, repository, stored citations, data contribution (backup yes, bundle no) | contract suite on both twins; migration rehearsed on a restored copy; data check | 2–3 |
| C3 | engine: `CorpusChatWorkflow`, the turn as a run on HTTP providers, reservations and caps, cancel, context facts | scripted run end to end; refusal table §2.8; no write possible (row counts) | 4–5 |
| C4 | operations: `ChatOperations` with the long-poll cursor; CLI `chat` and `chat ask` | REST/CLI snapshots; idempotency and revision refusals; cursor law (events after N, in order, none lost across a restart) | 3–4 |
| C5 | web: chat windows, model picker with cost, chips, map context menu | browser tests; ≤100 ms for opening and scrolling a conversation at 200 turns | 4–5 |
| C6 | CLI runtimes for chat via `/mcp/agent/corpus-reader` | scripted executable: role-only tools, built-ins refused; the plan pool applies | 2–3 |
| C7 | acceptance: the four questions scripted and live; reference pages and the user guide | #696's "done when" | 2 |
| C8 (later) | token streaming: SPI generation with `Feature.Streaming`, transient deltas | a resumed run re-sends no deltas; providers without the feature still work | 3–4 |

Total for C0–C7: **20–27 lane-days** (about 4–5.5 lane-weeks), plus C8 if the owner wants token streaming.

### 2.12 Risks

- **The redesign is not landed.** Chat built on today's ten tools needs the C0 fallback, and is then partly rewritten
  at T2. Mitigation: schedule chat after T2, or accept the 2 lane-days.
- **Small models and tool loops.** `ai-local` may loop or refuse to cite. The turn caps bound the cost. The eval set
  measures citation rate per provider, and the picker can mark models below a threshold.
- **Cost surprises.** A long conversation re-sends its history on every turn. Mitigation: a context window budget
  that summarises older turns server-side (a later slice), and the per-conversation cap from the start.
- **Ungrounded answers.** The model's background knowledge is shown apart, but a model can still put an uncited claim
  in `text`. The checker catches wrong citations, not missing ones. A lint pass that flags paragraphs without a
  citation is cheap and recommended for C7.
- **Privacy.** Questions and corpus passages go to the chosen provider. The picker says which provider sees the
  conversation, and `ai-local` is the private option.

## 3. #697 Artifacts

### 3.1 What it is

An artifact is a stored, versioned page built from the corpus. Histmersion serves it at `/artifacts/<id>`, in its
own tab. The agent creates and updates it from the chat (or from a research workflow). Each change is a new version.
The person can view, restore and delete versions.

### 3.2 Where it lives

Area **research**, feature `domain.research.artifacts` (question AQ5). Research sees library, catalogue, media and
automation (`modules.md` §3), so an artifact can link to sources, places, events, pictures, articles and goals
without a new edge. The agent tools are `AgentTool.Contribution`s that research registers, as it does today
(`ResearchAgentTools`).

| part | holds |
|---|---|
| `research-model` | `Artifact`, `Artifact.Version` (immutable), `Artifact.Document` (§3.4), `Artifact.Ref`, the size and format rules, `ArtifactService` (`Implementation` and `InMemory` over `ResearchState`), `ArtifactReferrer` (a `SourceReferrer` and the other areas' referrer ports), `ArtifactTools` (the agent's three tools) |
| `research-infra` | `PostgresArtifactRepository`, rows, stored JSON of the document, `V1xx__research_artifacts.sql` |
| `research-wire` | `ArtifactOperations`, records, Markdown |
| `research-surface` | `ArtifactControllers`; `page.ArtifactRenderer` (document → `Html`) and `page.ArtifactPages` (the served files) |
| `server` | the routes `/artifacts/...` beside `ServerPages` (`modules/server/src/main/scala/com/histmersion/server/ServerPages.scala`), registration |
| new Scala.js project `artifact-runtime` | the script every artifact page loads: map, timeline, gallery and citation widgets over the version's data (an enforcement change to the architecture table: a JS part that depends on `web-kernel`'s map facade and `boundary-dom` only; question AQ10) |

### 3.3 Storage and versioning

`V1xx__research_artifacts.sql` (owner: research):

- `artifacts`: `uid` (uuidv7), `slug` (unique, alias table `artifact_aliases` through `util.identity`), `title`,
  `current_version`, `allowed_hosts` (text[], set by the person only), `created_by`, `created_at`, `updated_at`,
  `revision`, `origin`;
- `artifact_versions`: `artifact_uid`, `n`, `document` (jsonb, its stored type), `data` (jsonb: the data snapshot,
  §3.5), `note` (what changed), `created_by` (an agent run, or the person), `created_at`, `bytes`; primary key
  `(artifact_uid, n)`. Append only: no UPDATE path exists in the repository, and a restore appends a copy of an old
  version as the newest;
- `artifact_files`: `artifact_uid`, `n`, `path`, `media_type` (CHECK: the allowed list), `content` (bytea), `sha256`.
  Only the free-HTML mode (§3.4, later) uses this table;
- `artifact_refs`: `artifact_uid`, `n`, `kind`, `ref`: every corpus object a version cites, for the referrers and the
  "used in" lists.

**Versioned like articles** (owner decision 2026-12-23). Artifacts use the same version model and surfaces as articles
(`domain.research.articles`: `Article.Version`, `VersionsControllers`, `VersionRow`, the operations `article_versions`
and `article_version`): every write — the agent's, the person's, a refresh, a restore — records a version with who made
it, when and why; the person lists an artifact's versions, opens any one (rendered as it was, with its own data
snapshot), compares two, and restores one (a restore appends, never rewrites). The operations mirror the article ones
(`artifact_versions`, `artifact_version`, plus `artifact_restore`), on REST, MCP and the CLI, and the web UI reuses the
article window's version list. Where the article code can be shared rather than copied (the version list, the
comparison, the restore rule), the artifact slice extracts it into a shared research part first, so the two cannot
drift; the slice's contract suite runs the same version laws on both. Bundles carry every version, and an import
merges them as articles' versions are merged.

Why the database and not a file store: artifacts are small (the default caps of question AQ7 are 2 MB per version
and 200 versions per artifact). Backups already cover the database. The bundle mechanism carries rows. Pictures are
not copied: a version references `picture:<uid>`, and the server serves it through the artifact's media route (§3.6).

### 3.4 The page format

Recommended for v1 (question AQ1): a **declarative document**, not free HTML. A document is a title and a list of
typed blocks:

| block | content |
|---|---|
| `text` | Markdown, rendered through `boundary-markdown` and `Html.sanitised` (`modules.md` §2), with `[source:x]` refs turned into citation links |
| `map` | a set of refs (places, events, findings) and an optional box; drawn by the runtime from the data snapshot over the local base map |
| `timeline` | refs with their periods; drawn by the runtime |
| `gallery` | `picture:` refs with captions; the rights line from media's licence policy |
| `table` | columns and rows of refs and text |
| `sources` | the bibliography, generated from every ref the document cites |

Why: every block names its refs, so the server can check each one before it stores the version (a ref that does not
resolve is refused, with the nearest keys suggested). Rendering is server-side and pure, so it gets property tests.
The page runs no agent-written script: the only script is `artifact-runtime`, which is built and reviewed with the
app. Updating a page means patching blocks, which suits a model better than rewriting HTML.

**Free HTML/CSS/JS** (#697's wording) can follow as a later mode, `Artifact.Document.Html(files)`, stored in
`artifact_files`. It is served under the same sandbox (§3.6) and checked for size, media types and outside
references (no `http(s)://` outside the allowed hosts). Agent-written script in the person's browser is safe only
because of the sandbox, so it ships after the sandbox's browser tests (A3) are green.

### 3.5 How a page reads corpus data

Recommended (question AQ2): a **snapshot plus a server-side refresh**. The page itself does no live reads.

- When the agent saves a version, the server takes the refs of the document and reads what each block needs (a
  place's point and period, an event's period, a picture's renditions and rights) through the owners' read services,
  under the agent's read grants. It stores the result as the version's `data`.
- The page gets its data as one generated script `data.js`, which defines the snapshot for `artifact-runtime`. A
  script tag loads it without CORS, and the page needs no `connect-src` at all.
- **Refresh** ("update the page with the sources we ingested since") is an operation: it re-runs the document's
  declared queries (a block may carry a `query: Filter` instead of a fixed ref list) and saves a new version whose
  note lists what changed. It can be run by the person, or by the agent from the chat.
- A live read endpoint for pages is the alternative #697 mentions. Sandboxed pages have an opaque origin, so live
  reads would need CORS answers to `Origin: null`. Every sandboxed frame on the web sends `Origin: null`, which turns
  an origin check into a bearer-token check: a per-artifact read token embedded in the page, scoped to declared
  queries and revocable. That is doable, but it is a second authentication path, and it is not needed for #697's
  "done when". Recommended: later, if a page really needs it.

### 3.6 Serving and the sandbox

Routes, in `server` beside `ServerPages`:

- `GET /artifacts/<slug>[?v=<n>]`: top-level navigation, authenticated like `/source` (cookie, key or trusted
  network, `research.read`). It answers a redirect to `/artifacts/<slug>/v/<n>/t/<ticket>/`. The ticket is an HMAC of
  (artifact uid, version, expiry), signed with the session key's secret (`server/SessionKey`), and expires after
  `artifacts.ticket-minutes`.
- `GET /artifacts/<slug>/v/<n>/t/<ticket>/<path>`: the page, `data.js`, the runtime, and the media of the version's
  `picture:` refs. Every subresource is a relative URL under the ticket path. The ticket authorises exactly that
  version's files and declared media and nothing else, and it is checked on each request.

Every artifact answer carries:

```
Content-Security-Policy: sandbox allow-scripts allow-popups; default-src 'none'; script-src 'self';
  style-src 'self'; img-src 'self' <allowed hosts>; font-src 'self' <allowed hosts>; connect-src <tiles only>;
  base-uri 'none'; form-action 'none'; frame-ancestors 'none'
Cross-Origin-Opener-Policy: same-origin
X-Content-Type-Options: nosniff
Referrer-Policy: no-referrer
```

What this buys, and how each property is tested (Playwright, A3):

- `sandbox` without `allow-same-origin` gives the page an **opaque origin**. Its requests are cross-site, so the
  `SameSite=Strict` session cookie is not sent. It cannot read any API answer (no CORS). It cannot read
  `index.html`'s `<meta name="histmersion-csrf">`. Test: a hostile artifact script tries `fetch('/api/session')`,
  `fetch('/api/sources', {method:'PUT'})` with and without credentials, an `<img>` to a write-shaped GET, and reading
  `document.cookie`. Each fails, and the server log shows no authenticated request.
- `Access` already refuses a change that carries the cookie without the CSRF header (`ForgedRequest`, `web.md` §6),
  and the registry checks Host and Origin first (G71, `features.md` §5). The suite asserts that a change sent from
  the artifact, with `Origin: null`, is refused, and adds that refusal to the Origin check if it is not already
  there.
- No outside network unless the person allowed a host. `allowed_hosts` is written only by the person's operation
  (`artifact_hosts`), never by an agent tool.
- Base-map tiles: the runtime draws the map with the vendored MapLibre over the server's own base-map tiles. Tiles
  hold no corpus data, so their route may answer `Access-Control-Allow-Origin: null` to a GET that carries a valid
  artifact ticket. Corpus points come only from the snapshot. (Question AQ4 confirms that tiles count as
  non-corpus.)
- The page is never framed by the app (`frame-ancestors 'none'`). The web UI opens it in a new tab. A preview inside
  a window is a later question, because it needs `frame-src` in the app's CSP.

### 3.7 Permissions

Two new permissions in `api.kernel.operation.Permission` (`modules/wire-kernel/.../operation/Permission.scala`) and
their grant classes in `domain.kernel.grant`: `artifacts.read` and `artifacts.write`. Opening, listing and versions
need `artifacts.read`. Restore, delete, rename, hosts and refresh need `artifacts.write`.

**The agent's writes** are the exception to "agents read; people write" (`agents.md` §2), so they need the owner's
decision (question AQ3). Recommended: the agent writes artifacts directly, without an approval, within these limits:

- a third permission, `artifacts.draft`, whose only service methods are `ArtifactService.create` and
  `ArtifactService.addVersion`. The engine lends it with the tool's grant to the `artifact-maker` role only, never
  to `corpus-reader`. `AgentTool.Contribution` gains `writes: Set[Contribution.Write]` with one case, `Artifacts`.
  The law of §2.3(2) becomes "no role's writes reach beyond `Artifacts`";
- the agent can add a version only to an artifact it created in the same conversation, or one the person attached
  to the conversation in this turn. Otherwise the tool answers `Refused`;
- the agent can never delete, restore, rename or set hosts;
- every version is immutable and restorable, so a bad agent write costs one restore.

Why not approvals: an artifact is the person's own page, not corpus that other work depends on. Every change is
already a reviewable, reversible version, and an approval per edit would make "make me a page" a two-step chore. The
alternative stays open: a `ProposalEffect` that creates the version when the person approves it (M9 S8).

### 3.8 The agent's tools

Three contributions, `artifact-maker` role (the chat offers it when the person asks for a page; question AQ3):

| tool | input | does |
|---|---|---|
| `artifact_save` | `slug?`, `title`, `document`, `note` | creates the artifact, or adds a version; checks every ref; takes the data snapshot |
| `artifact_patch` | `slug`, `blocks: [{at, replace \| insert \| remove}]`, `note` | adds a version from the newest one with the block edits applied (a pure function, tested) |
| `artifact_read` | `slug`, `version?` | the document and its refs, so the model can edit what is there |

A conversation turn that saved a version shows it as a link chip ("Opened version 3 of the page"). From a research
workflow (later), a workflow step proposes an artifact through the same service under its run's grant.

### 3.9 Links, deletion, bundles and backups

- **Links.** `artifact_refs` makes "used in pages" lists possible on a source, place, event, picture and article. A
  goal links an artifact through a new `Goal.Link.Kind.Artifact`. This needs no schema change: `goal_links.kind` is
  text without a CHECK (V109 l.1313), and the vocabulary CHECK that `persistence.md` §4 plans for it would include
  `artifact`. That table is automation's, so research's migration does not touch it. Personal bookmarks and notes
  reach artifacts through a `Referable` contribution.
- **Renames** of cited objects do not touch the immutable versions. Citation links in a page point to the resolver
  (`/r/<kind>:<key>`, which follows aliases), and `artifact_refs` is updated through `SourceReferrer` and its
  siblings, in the owner's transaction.
- **Deleting a cited object** keeps the artifact: the snapshot still holds what was shown, and the page marks the ref
  as "no longer in the corpus" on its next refresh. Deletion is not refused because of an artifact (question AQ11).
- **Deleting an artifact** (person only): a tombstone through `util.identity` so a bundle merge propagates it, then
  the rows are removed. Restore from a backup is the undo.
- **Backups**: the tables are in the database, so they are in backups. The data contribution lists them, and
  `Backup.Share` needs no store.
- **Bundles**: a carried kind `ArtifactsCarried` (artifacts, versions, refs; files later), with merge rules: same
  `uid` means the same artifact, versions are a union by `(uid, n, sha256)`, and a different version with the same
  number is renumbered on the importing side and noted (question AQ8). Mirror: none in v1.
- **Export** as a standalone zip (`artifact_export`): the rendered files, `data.js`, the runtime and the media
  renditions the licence allows. Later (question AQ6).

### 3.10 Tests

- Pure: document → `Html` rendering (sanitised, with property tests over hostile Markdown as `SanitisedPropertySuite`
  does), block patching laws (patch then read equals the edited document; failed edits change nothing), ref
  extraction is total, size caps, ticket sign/verify (expiry, wrong version, tampered).
- Contracts on both twins: create, add version, restore appends, delete tombstones, append-only (no repository path
  updates a version), the agent-ownership rule of §3.7, concurrent versions serialised by revision.
- Grants: the agent cannot reach any write but `addVersion`/`create` (law); the `corpus-reader` role has no artifact
  write (compile error, §2.3(1)).
- Browser (Playwright): the sandbox tests of §3.6. Opening a page from the list opens a new tab. The page renders map,
  timeline and gallery from the snapshot with no request outside the ticket path and the tile route.
- End to end, scripted: #697's "done when" (create from the chat, open, change, see and restore an earlier version).
- Bundles: export then import on an empty `*_test` home equals the source home (artifacts, versions, refs). A merge
  with a diverged version renumbers and notes it.

### 3.11 Slices (after chat's C1–C4)

| slice | contents | proves / checks | lane-days |
|---|---|---|---:|
| A1 | model and storage: records, versions, refs, caps, migration, repository, `ArtifactService` with twins | contracts; append-only; migration rehearsed | 4 |
| A2 | document format and renderer; `artifact-runtime` (enforcement-only PR for the new JS part first) | rendering properties; runtime laws on jsdom | 5 |
| A3 | serving: routes, tickets, CSP sandbox, media and tile routes | the Playwright sandbox suite of §3.6 | 4 |
| A4 | operations and UI: list, show, versions, restore, delete, rename, hosts; artifacts window; CLI | REST/CLI snapshots; `Allowed[P]` on write controls; ≤100 ms list | 3–4 |
| A5 | agent: `artifact-maker` role, the three tools, `artifacts.draft`, the chat hand-off | grant laws; scripted "done when" | 4 |
| A6 | links and referrers: `artifact_refs` upkeep, goal link kind, `Referable`, resolver links | rename and delete of every referable kind leaves no dangling ref (G102 suite) | 2–3 |
| A7 | bundles: carried kind, merge rules | round trip and diverged merge | 3 |
| A8 | refresh: declared queries, a new version with a change note | refresh twice with no corpus change adds no version | 2–3 |
| A9 (later) | free HTML mode; standalone export | sandbox suite re-run with hostile pages; export opens offline | 3–4 |

Total for A1–A8: **27–30 lane-days** (about 5.5–6 lane-weeks), plus A9.

### 3.12 Risks

- **Sandbox behaviour differs across browsers.** Cookie handling in opaque-origin documents, and CSP `sandbox` as a
  header rather than an iframe attribute, are the load-bearing parts. The Playwright suite runs on Chromium; WebKit
  and Firefox runs are recommended before A9 lets in agent-written script.
- **The format is too narrow.** Typed blocks cannot express everything a person may want. Mitigation: A9, and a
  `text` block that accepts sanitised HTML tables and figures.
- **A new JS project.** `artifact-runtime` is a new part in the architecture table (an enforcement change) and a
  second Scala.js link in the build. Alternative: the runtime is a second entry point of `web` (no new part, but the
  page's whole dependency set is linked into every artifact).
- **Storage growth.** Snapshots are repeated per version. The caps bound the growth, and the storage figures
  (M8 S12) count the tables. A version can store its data as a diff later if needed.

## 4. #475 Goal progress as a kanban board with nested goals

### 4.1 What exists

- Goals have five statuses: `planned`, `seeding`, `compiled`, `reviewed`, `done`
  (`modules/automation/model/.../subjects/Goal.scala:34`; table comment in
  `modules/util/database/infra/.../V109__schema.sql:1368`). Each goal has a parent (`goals.parent_slug`, `parentUid`
  in `StoredGoal`), and cycles are refused (M9 S2).
- Progress on master is the goal's managers' item counts, done of done plus open
  (`git show origin/master:modules/web/src/main/scala/com/histmersion/web/ResearchOverview.scala`, `progressOf`
  l.54). Next's `ObjectiveProgress` is a stub (`modules/automation/model/.../workflows/ObjectiveProgress.scala`). M9
  S12 extends it with batched facts per goal: sources, articles, unreviewed, compile open, last stop, gathering
  (`../m9/s11-s13-plan.md` l.251). #124 adds progress, rate and an estimate (S12), and the status history comes with
  V118.
- `Goal.Patch` has no revision, and its `parentSlug: Option[Slug]` cannot clear a parent
  (`modules/automation/wire/.../goals/Goal.scala:315`). G85 asks for compare-and-set on a revision. A drag that loses
  a race must be refused, not silently overwrite.
- Order: `goal_focus.priority` and `pinned` (V109 l.1296) give a ranking. There is no manual card order.

### 4.2 Columns and cards

- **Columns are the five statuses** (question KQ1). A goal is in its own status's column. "Blocked" is not a column.
  It is a badge on the card with #121/#128's reason ("waits for plan approval", "starved: quota"), because a blocked
  goal still has a status, and a column per reason would make the board change shape with the scheduler.
- **A card** shows the title, slug, status badge, a progress bar from the S12 facts
  (`Progress = done / total` over the objective's units, explained in the tooltip: "4 of 9 articles reviewed"), the
  #124 rate and estimate ("about 3 weeks" / "can't estimate: blocked on X"), the focus marks (active, pinned), and
  the blocker badge.
- **Order within a column** is total: pinned first, then focus priority (descending), then active, then
  `Goal.Slug.listed`. It matches the twin's comparator (the deterministic-order rule).

### 4.3 Nesting

Recommended (question KQ2): **swimlanes per top-level goal**.

- Each root goal has a lane. The lane holds the root and all its descendants, each in its own status's column,
  indented by depth, with a thin line to its parent when both are in the same column. Goals without a parent and
  without children share one "Other goals" lane.
- **A parent's progress rolls up** its subtree: a pure `Rollup.of(tree, facts)` sums the units of the parent and
  every descendant, so the parent's bar reflects its children (#475). The card shows both, "own 2/3 · with sub-goals
  11/20". Laws: the rollup of a leaf is its own progress; a parent's total is the sum of its children's totals plus
  its own; the rollup terminates on any input (a cycle that slipped into stored data is reported, not looped).
- **Depth.** Three levels are shown expanded. Deeper levels collapse into a "+N sub-goals" row that expands in place.
  Lanes collapse to their root card. The collapsed lanes live in the hash (`HashState`, `Hashed` laws), so a reload
  keeps them.
- **A parent with children in different states** sits in its own column. Its card has a strip of five small counts
  (children per status) that shows the spread at a glance.

### 4.4 Drag to change state or parent

Two writes, both through one operation so the history and the creator are recorded once:

- `GoalOperations.MoveGoal` (new, `research.write`): input `{ slug, revision, status?, parent?: Set(slug) | Clear }`
  → `Goal`. It calls `GoalRecordService.patch` with the status and parent changes under compare-and-set on the
  goal's revision. A stale revision answers `Conflict` and the board reloads that lane. The parent change reuses the
  cycle check. With V118 in place, each status change appends its history row with `via = web` (ADR 0029). The
  alternative is to add `revision` and a clearable parent to `PatchGoal`. That is the G85 fix every goal write needs
  anyway, and `MoveGoal` would then be a thin CLI/web projection of it (question KQ3).
- **Status moves are free, with two confirmations** (question KQ4): moving to `done` while descendants are not done,
  and moving a goal backwards out of `done`. The confirmation is the projection's `confirmation` (as other risky
  operations declare it), so the CLI asks the same question.
- **What the engine does after a move** is the engine's existing reaction to a status change (S11–S13: ensure,
  advance, seeding stops). The board adds no rule. The S13 rule "advance is monotone" applies to the engine's own
  moves, not to a person's.
- **Reparent by drag**: drop a card onto another card's title to make it a child. Drop it onto the lane header of
  "Other goals" to clear the parent.
- **Keyboard and phone**: every card has a menu with "Move to → <status>" and "Make sub-goal of…". The drag is a
  shortcut for these, not the only way. On a phone, the board shows one column at a time with a status selector
  (M10 S11's narrow layout), and moves use the menu.
- **Entitlements**: the drag handles and menu items exist only with `Allowed[ResearchWrite]`. A reader gets a
  read-only board (`web.md` §2).

### 4.5 The read: one operation, one window

- `GoalOperations.Board` (`research.read`), in automation (it joins nothing across areas: the facts come through the
  `ObjectiveProgress` contributions, and the blockers come from S12's `why`/`stalls`): input optional filter (tags,
  region, root goal) → `Goal.Board { lanes: [{root, goals: [{goal, depth, parent, progress, rollup, rate, estimate,
  blocker?, focus}]}] }`. It is one batched read: the goals, the facts for all of them in one `facts(goals)` call per
  contribution, the focus rows and the latest scheduler pass. No per-card request. Budget: ≤100 ms at the live goal
  count (to be measured; master's live copy had about a hundred goals).
- **Web**: `WindowKey.GoalBoard` (wire `goals-board`), opened from Research › Goals as a second view beside the tree
  (`WindowKey.Goals`). A card click opens `WindowKey.GoalPage(slug)`. After a move, the board reloads the affected
  lane through the one `Request`. A run that settles reloads it too, as master's goal window does
  (`ApprovalsView.changed`).
- **CLI**: `histmersion goals board` renders the board as Markdown, one section per column with indented
  sub-goals (generated from the descriptor). `histmersion goals move <slug> --status … | --parent … | --no-parent`
  for the write.
- **MCP**: the board's Markdown is a read an agent rarely needs. Recommended (question KQ6): REST and CLI only, with
  the rationale in the operation, and agents use `search kind: goals` (`mcp-redesign.md` §5.2).

### 4.6 Tests

- Pure: the lane construction (every goal in exactly one lane, depth equals the path length, order total), the
  rollup laws of §4.3, the move confirmations as a total table over (from, to, children's states).
- Contracts on both twins: `MoveGoal` with a fresh and a stale revision, a cycle refused, a cleared parent, the
  status history row (once V118 exists), idempotent repeat.
- Browser: drag and keyboard move produce the same request, a reader sees no handles, a collapsed lane survives a
  reload, and the hover and drag feedback stay within 100 ms at live density.

### 4.7 Slices

| slice | contents | proves / checks | lane-days |
|---|---|---|---:|
| K1 | `Goal.Board` read, lanes, rollup, order; needs S12's `ObjectiveProgress.facts` and `why` | pure laws; contract on both twins; budget at live density | 3 |
| K2 | `MoveGoal` (or the `PatchGoal` revision fix), confirmations, CLI `goals move` | stale revision refused; cycle refused; history row with V118 | 2–3 |
| K3 | the board window: columns, lanes, cards, collapse, drag, keyboard menu, narrow layout | browser tests; `Allowed[P]`; hash laws | 4–5 |
| K4 | CLI `goals board`, reference pages, user guide | snapshots; docs build | 1–2 |

Total **10–13 lane-days** (about 2–2.5 lane-weeks). It can run in parallel with chat (it shares nothing with it).

### 4.8 Risks

- **Progress means different things for different goals.** A goal with no linked articles has no units. Its card
  says "no measurable work yet" instead of an empty bar, and the rollup counts it as zero of zero (a law).
- **Status moves trigger automation.** Dragging a goal to `seeding` may start a seeding manager. The confirmation
  names what will start (from the scheduler's dry pass) when the engine would react.
- **Board density.** Hundreds of goals in five columns make lanes tall. Collapsed lanes by default above a count
  (`ui.goals-board.expand-max`) and lane virtualisation (#102) keep it usable.

## 5. Order, totals, and what to keep cheap before the cut-over

```
cut-over ── mcp-redesign T1–T2 ── C1…C7 (chat) ── A1…A8 (artifacts) ── C8, A9 (later)
        └── V118 (status history) ── K1…K4 (board), in parallel with chat
```

| feature | lane-days | depends on |
|---|---:|---|
| chat (C0–C7) | 20–27 | M9 S3–S7 (engine, grants, providers, budgets), mcp-redesign T1–T2 (or C0's fallback), M10 S1 (windows) |
| artifacts (A1–A8) | 27–30 | chat C1–C4, M10 S1, the Playwright harness (M10 Q1), an enforcement-only PR for `artifact-runtime` |
| board (K1–K4) | 10–13 | M9 S12 (`ObjectiveProgress.facts`, `why`), #124 and V118 for history, M10 S1 and S8 |

Total about **57–70 lane-days** (11.5–14 lane-weeks), or about 5 calendar weeks on three lanes, since the board runs
beside chat and artifacts follow chat.

Nothing here is needed before the cut-over. Four small choices in the work already planned keep these features
cheap. None of them changes the cut-over's scope:

1. M9 S3: keep `AgentDefinition`'s tool tuple open to a `ReadTool` bound (§2.3(1)). This means not sealing the
   definitions in a way that a `ReadOnlyDefinition` cannot extend.
2. mcp-redesign T2: make every research-toolset answer print R4 references. The chat's citation check depends on it.
3. M9 S12: return `ObjectiveProgress.facts` as units with a total (done of total), not only counts, so the board and
   the overview share one measure.
4. Any slice that touches `PatchGoal`: add the revision (G85) and a clearable parent.

## 6. Questions for the owner

| # | question | options | recommendation |
|---|---|---|---|
| CQ1 | Where chat runs | (a) a workflow in the M9 engine, a turn = a run; conversations in `domain.automation.chat` · (b) a separate surface with its own model loop | **(a)**: budgets, trace, cancel, providers and grants exist once |
| CQ2 | Streaming | (a) event-level (tool calls, answer) over a long-poll cursor now, token streaming later as an SPI feature · (b) SSE with token streaming from the start | **(a)**: no second request path in the page, no new projection kind |
| CQ3 | Chat on MCP | (a) REST and CLI only · (b) MCP too | **(a)**: an MCP client is already a model with the research toolset |
| CQ4 | Conversations in backups and bundles | (a) backups yes, bundles no, kept until deleted · (b) both · (c) neither, with a retention window | **(a)** |
| CQ5 | The model's own knowledge | (a) allowed, shown apart as "not from your corpus" · (b) forbidden: corpus-only answers | **(a)**: #696's wording ("the model's own knowledge as context") |
| CQ6 | Raw `sql` in the chat role | yes / no | **no** (mcp-redesign Q5): the toolset covers the four questions |
| CQ7 | "The place we are" | (a) a picked place or the map's view · (b) browser geolocation too | **(a)** now: a person's location would go to the provider; (b) later behind an explicit per-question consent |
| CQ8 | Default caps | per turn, per conversation, calls per turn | proposal: 0.50 USD and 12 calls per turn, 5 USD per conversation, all settings |
| CQ9 | Chat's tools | (a) after mcp-redesign T2, on its research toolset · (b) now, with four hand-written catalogue/media contributions | **(a)** if T2 lands before M13, else (b) |
| CQ10 | CLI runtimes' sessions | (a) a fresh invocation per turn with the transcript · (b) resume the runtime's own session | **(a)** in v1: no runtime-side state to fence or restore |
| AQ1 | Artifact format in v1 | (a) typed blocks rendered by the server, one reviewed runtime script · (b) free HTML/CSS/JS from the agent | **(a)**, with (b) as a later mode under the same sandbox |
| AQ2 | Data | (a) snapshot per version plus server-side refresh · (b) live reads from the page with an artifact token | **(a)**; (b) only if a page needs it |
| AQ3 | Agent writes | (a) the agent writes artifact versions directly under `artifacts.draft`, only to artifacts of its conversation, never deletes · (b) every version through an approval | **(a)**: an explicit, bounded exception to "agents read; people write" |
| AQ4 | Outside hosts and tiles | (a) none by default, the person allows hosts per artifact; the local base-map tiles count as non-corpus · (b) a global allow-list | **(a)** |
| AQ5 | Owner area | research · a new area | **research**: it already sees every area an artifact cites |
| AQ6 | Standalone export (zip) | now / later | **later** (A9) |
| AQ7 | Size caps | per version and per artifact | proposal: 2 MB per version, 200 versions, as settings |
| AQ8 | Bundles carry artifacts | yes / no | **yes**, merged as a union of versions |
| AQ12 | Versioning | like articles · own model | **decided (owner, 2026-12-23): like articles** — same version model, list, view, compare and restore, shared code where possible (§3.3) |
| AQ9 | Hand editing by the person | now / later | **later**: v1 has restore; an editor for blocks follows |
| AQ10 | The page runtime | (a) a new Scala.js part `artifact-runtime` (enforcement change) · (b) a second entry point of `web` | **(a)**: a small, separately reviewed script per page |
| AQ11 | Deleting a cited source or place | (a) allowed; the page keeps its snapshot and marks the ref gone · (b) refused while an artifact cites it | **(a)** |
| KQ1 | Columns | (a) the five statuses, blocked as a badge · (b) statuses plus a "blocked" column | **(a)** |
| KQ2 | Nesting | (a) swimlanes per root goal, descendants indented, rollup on the parent · (b) children nested inside the parent's card | **(a)**: every goal stays draggable in its own column |
| KQ3 | The write | (a) `MoveGoal` · (b) fix `PatchGoal` (revision, clearable parent) and use it | **(b)** if it lands first (it fixes every goal write); otherwise (a) |
| KQ4 | Free moves | (a) any status to any, confirming "done with open sub-goals" and leaving `done` · (b) only forward moves | **(a)**: the person overrides the engine; the engine's own moves stay monotone |
| KQ5 | Manual order within a column | (a) no: focus priority orders cards · (b) yes, a new `board_rank` column | **(a)**: one ranking, the focus's |
| KQ6 | Board on MCP | REST + CLI only / MCP too | **REST + CLI only** |
| KQ7 | The progress measure | (a) S12's objective facts (articles reviewed of linked, sources) · (b) master's manager item counts | **(a)**, with the manager counts in the card's tooltip |

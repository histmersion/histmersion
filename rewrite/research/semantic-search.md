# Semantic search over sources, passages and articles (#865)

Status: **research, proposal for the owner** (2026-12-31). Read against `origin/next` `3c1638e01e`. Live figures come
from read-only `SELECT`s and one `EXPLAIN ANALYZE` on the live corpus, taken the same day. Web facts were checked the
same day, and each names its source where it is used.

**The question (#865).** Search is lexical. A question worded differently from the source ("why did palace economies
fail" against "systems collapse of the Late Bronze Age") finds nothing unless the words overlap. #82 treats local
embeddings as a late step of the local-model trial. This document treats semantic search as a capability of its own,
and §12 covers what it means for the agents.

**Short answer.**

1. **Store.** Use pgvector in the bundled PostgreSQL. conda-forge builds it for PostgreSQL 18 on every platform the
   bundle ships, so it is one line in `runtime/postgres/pixi.toml`. Vectors are `halfvec(1024)` in one
   content-addressed table with one HNSW index. The table is keyed by the SHA-256 of the embedded text, so a body
   rewrite that leaves the text unchanged costs nothing.
2. **Embeddings.** A new plugin SPI kind, `TextEmbedder`, with a first-party keyless `embed-local` plugin. It speaks
   the OpenAI-compatible `/v1/embeddings` that `llama-server` serves, and so do Ollama, LM Studio and vLLM. The
   recommended default model is **Qwen3-Embedding-0.6B** (Apache-2.0, multilingual, 1,024 dimensions, 32k context,
   about 0.64 GB as Q8_0 GGUF). Each model is pinned as an *embedding space*. Changing the model builds a new space
   beside the old one and switches to it in one step once it is complete.
3. **Grain.** v1 embeds the existing 4,000-character FTS chunks plus each source's title and summary. Findings and
   article sections follow. No new chunker is needed, and the two rankers rank the same units.
4. **Query.** Filters narrow the candidates first (the existing `where`), then a lexical list and a vector list are
   fused by reciprocal rank fusion. The fusion is pure Scala in the domain, shared by the Postgres service and its
   InMemory twin. `search` gains `mode = lexical | semantic | hybrid`, and every answer says which mode answered and
   why.
5. **Freshness.** What still needs a vector is derived, never queued: "a live digest with no vector in the active
   space". One `util.jobs` job does both the backfill and the incremental updates, and it is idempotent and resumable
   by construction.

**For the agents (§12):** no new tool. `mode` goes on `search` and `passages`, and "more like this" goes on the
redesign's `related`. Every result keeps its score and says why it matched. The writing guide gains one rule:
similarity is a lead, never evidence.

Size: **about 25–32 lane-days** for the capability (§11) plus **about 9–12** for the agent side (§12.7). S0, a
measurement on a restored copy with an eval set taken from the corpus itself, comes first and decides the model and the
dimension before any Scala is written.

## 1. How search works on next today

### 1.1 The store

`modules/util/database/infra/src/main/resources/db/migration/V109__schema.sql`:

| table | full-text column | index |
|---|---|---|
| `articles` (l. 784) | `tsv` generated: title A, summary B, `left(body, 900000)` C, `english` (l. 794) | `articles_tsv_gin` (l. 3395), `articles_title_trgm` |
| `source_chunks` (l. 2207) | `tsv` generated: `heading || ' ' || body`, `english` (l. 2212) | `source_chunks_tsv_gin` (l. 4144) |
| `sources` | `tsv` generated: title A, summary B, `english` (l. 2254) | `sources_tsv_gin` (l. 4193), trigram on title and authors |

The extensions are `btree_gist` (l. 59), `pg_trgm` (l. 72) and `postgis` (l. 85). There is no `vector`, no embedding
column and no similarity query anywhere on next. The highest migration on next is `V121`, so the next free number
today is V122.

Chunks are written whole per source: `PostgresSourceRepository.scala:314-315` deletes a source's chunks and inserts
them again from `Body.chunks`. `Body.cut` (`modules/library/model/.../sources/Body.scala:66`) splits by heading and
paragraph up to `chunk-chars = 4000` (`reference.conf:409`, sized because "tsvector caps a row at ~1 MB").

### 1.2 The library's search feature

- **`SearchService`** (`modules/library/model/.../search/SearchService.scala`) has `sources`, `selection`,
  `membership`, `spots`, `facets` and `histogram`, each over a `Filter`. It has an `Implementation` over a
  `Transactor` and a `Search.Repository`, and an `InMemory` over `SharedState[LibraryState]`. The InMemory twin
  matches words with `Words.foundAcross` over the chunks and has no notion of rank.
- **Words** go through `websearch_to_tsquery('english', …)` (`PostgresSearchRepository.scala:332`). `chunks` (l. 164)
  picks each source's best chunk by `ts_rank_cd`, and damps chunks headed references, bibliography, notes or index by
  ×0.001. The service caches that per `(words, generation)` in `Remembered`, where the generation is `sum(weight)` over
  `map_changes` (l. 158).
- **Relevance** (`ranked`, l. 272) orders by `ts_rank_cd(s.tsv) + best chunk rank`, then `cited_by_count`, then
  citekey. The other sorts are cited, period, newest, oldest and title (`Filter.Sort`, `Filter.scala:170`).
- **Filters** are one SQL `where` (l. ~370). It covers words (the source tsv OR a matching chunk), title, tags (all),
  authors (any), places (named, or reached through the gazetteer scope), topics, statuses, publication years, the
  deep-time span (`int8range` overlap on the source or any finding), the box, and the goal restriction. The proved
  filter algebra is in `modules/library/verified/.../search/Filter.scala`, with `FilterLawSuite`.
- **Snippets** come from `ts_headline` on the best chunk (l. 480–502).
- **Passages** (`Passages.found`, `modules/library/model/.../sources/Passages.scala`) is a literal or regex scan of one
  source's body, with a time limit. The catalogue's `Passage.Source` (`PostgresPassageSource.scala`) uses it, and its
  `naming` finds sources by `phraseto_tsquery` over chunks.
- **Articles** (`PostgresArticleRepository.scala:395-409`) match by `websearch_to_tsquery` on `a.tsv` or by ILIKE on
  the title, and rank by `ts_rank_cd`.

### 1.3 Surfaces

- **Operations.** `SearchOperations` (`modules/library/wire/.../search/SearchOperations.scala`) declares `Sources`,
  `Quick`, `Labels`, `Timeline`, `Feed` and `Spots`, all `Requires[Permission.LibraryRead]`. MCP, REST and CLI project
  them. The `Sources` guidance already warns about the lexical limit: "an AND is evaluated within one chunk, so `sea
  peoples pottery` matches only when all three words appear in the same ~4 000-char section".
- **Web.** `web/shell/TopSearch.scala` (quick search), `web/explore/SearchDraft.scala` and `FiltersPanel.scala`.
- **Agents.** §12.1.

### 1.4 Current lexical latency

`EXPLAIN ANALYZE` of the chunk match for `bronze age collapse drought` (top 50 by `ts_rank_cd`): **8.0 ms** to execute,
8.0 ms to plan, 1,484 buffers hit. Lexical search is cheap, and the semantic half must stay in the same range.

## 2. Live volumes (2026-12-31, read-only)

| what | rows | text | note |
|---|---|---|---|
| sources | 1,476 (1,468 with a summary) | 1.9 M chars of title + summary | `sources` is 247 MB with `ocr_markdown` |
| source chunks | **142,339** from 1,444 sources | ≈ **363 M chars** (sample: mean 2,547, median 2,946, p95 3,971, max 4,000) | table 987 MB + 242 MB of indexes |
| largest sources by chunks | beekes2010 2,549; eder2021 2,364; eliade1987 1,883 | | a large book is ≈ 1.6 M tokens |
| findings | 18,099 | 2.9 M chars (mean 161, max 867) | 18 MB |
| articles | 1,944 | 35.5 M chars (mean 18,244), ≈ 20,000 `##`/`###` sections | 64 MB |
| article versions | ≈ 3,000 | | not embedded |
| acquisition candidates | 299,094 (172,814 with an abstract) | | §12.3: candidate de-duplication |
| goals | 214 | | |
| places (for scale) | 1.82 M | | 3.5 GB, the largest table |

**Growth.** Sources added per month: 248 in August, 29 in September, 940 in October (the seed), 111 in November and
148 in December. That is about 100–150 a month at a steady rate, or 10,000–15,000 chunks.

**Languages.** A 2 % sample (3,436 chunks) checked by keyword heuristics, so only a rough guide: about 87 % English,
5–7 % German, about 4 % French and about 1 % Polish. A multilingual model matters for roughly one chunk in eight.

**Server.** PostgreSQL 18.6 on aarch64 Darwin, `shared_buffers` 2 GB, `maintenance_work_mem` 64 MB. `vector` is not
available: of the extensions asked about, `pg_available_extensions` lists only postgis 3.6.4 and pg_trgm 1.6.

**What gets embedded:**

| set | vectors | tokens (≈ 3.8 chars a token) |
|---|---|---|
| chunks | 142,339 | ≈ 95 M |
| source title + summary | 1,476 | ≈ 0.5 M |
| **v1 total** | **≈ 144,000** | **≈ 96 M** |
| findings | 18,099 | ≈ 0.8 M |
| article sections | ≈ 20,000 | ≈ 9.3 M |
| **all** | **≈ 182,000** | **≈ 106 M** |
| candidate abstracts (optional, §12.3) | 172,814 | ≈ 45 M |

## 3. Store options

### 3.1 pgvector in the bundled PostgreSQL (recommended)

**The release.** pgvector **1.0.0** came out on 2026-12-08. It turns on iterative HNSW index scans by default, speeds
up `halfvec` distances on F16C and SVE2, lowers memory use during HNSW vacuum, and drops PostgreSQL 13 and 14. 0.8.7
(2026-10-01) fixed an IVFFlat build overflow. Indexes take up to 2,000 dimensions for `vector` and 4,000 for `halfvec`
(pgvector's `CHANGELOG.md` on GitHub).

**How the bundle gets it.**

- **Today's runtime.** The bundle's PostgreSQL is a pixi environment from conda-forge (`runtime/postgres/pixi.toml`:
  `postgresql = "18.*"`, `postgis = "3.6.*"`, platforms osx-arm64, linux-64 and linux-aarch64).
  `scripts/bundle/runtimes.py` `postgres()` copies `bin`, `lib` and `share`, records the relocation prefix, and
  collects the licences from `conda-meta`.
- **The package.** conda-forge's `pgvector-feedstock` builds against PostgreSQL 18 (`.ci_support/osx_arm64_.yaml`:
  `postgresql: '18'`) for osx-arm64, linux-64, linux-aarch64 and other platforms. Its `main` is at **0.8.6**
  (2026-08-20), with bot PRs for 0.8.7 and 1.0.0 open.

So the steps are:

- **Add and re-lock.** Add `pgvector = ">=0.8.6"` to `[dependencies]` and re-lock. `vector.dylib` or `vector.so` lands
  in `lib/`, and `vector.control` with its SQL in `share/extension/`, beside PostGIS. The existing relocation covers
  it; we compile nothing and relink nothing.
- **Extend the checks.** The runtime check in `runtimes.py` (l. 192) gains `CREATE EXTENSION vector; SELECT
  '[1,2]'::halfvec <=> '[2,1]'::halfvec;`, and the pixi task `pg-version`'s grep gains `vector`.
- **Licence.** pgvector is under the PostgreSQL licence, which is compatible with the AGPL. It reaches
  `THIRD-PARTY.md` through the conda metadata the script already reads.
- **Test databases.** The dev and CI test databases use the same runtime (`scripts/dev/test-db.sh`), so the re-lock
  gives them the extension too.
- **Version.** Take 1.0.0 once conda-forge merges it. Nothing here needs 1.0: on 0.8.x the session sets
  `hnsw.iterative_scan = relaxed_order` itself.

**Migration.** `CREATE EXTENSION IF NOT EXISTS vector` goes in the forward migration. A database whose PostgreSQL lacks
the extension then fails Flyway, and the server exits 3. That is right for a PostgreSQL the bundle supervises, but it
makes the release order matter: the runtime with pgvector ships in the same release as the migration (decision D2).

**Backups.** `LiveArchives` and `StoredArchives` run `pg_dump` with an `excluded` list (`Schema.Table.excludedRows`,
`StoredArchives.scala:165`). Vectors are derived data:

- excluding their rows keeps backups at today's size (§9 would otherwise add about 0.4–0.8 GB);
- a restore re-embeds through the pending job (§6);
- the schema, the extension and the index definitions stay in the dump, so a restore works on any runtime that has
  pgvector (decision D8).

**Bundles (`.hmx`).** Embeddings are not a carried kind. Two instances may run different spaces, and after a merge the
pending set is derived again, so the receiving instance's job embeds the merged chunks. Nothing in
`util.data.exchange` changes.

**Native image and JDBC.** No pgvector-java is needed. A vector crosses as text (`'[0.12,…]'::halfvec`), written and
read by one boundary codec in the repository. That means no new JDBC type, no reflection and no new reachability
metadata in the server. The plugin parses the HTTP JSON with a Kindlings-derived codec. The tracing-agent rule still
applies when the slice lands.

**HNSW against IVFFlat:**

| | HNSW | IVFFlat |
|---|---|---|
| build | slower (a graph); needs `maintenance_work_mem` ≥ the graph for an in-memory build; parallel workers | fast, but needs the data first (k-means over existing rows) |
| empty table | can be created empty and grows by insert | lists are trained on what is there; a corpus that doubles needs a rebuild |
| recall and speed | better at the same speed; `ef_search` tunes it per query | `probes` tunes it; recall falls as the data drifts from the training |
| filtered queries | iterative scans (default in 1.0) keep scanning until enough rows pass | iterative too, but worse recall under selective filters |
| fit here | **yes**: steady growth, incremental ingest, ≈ 0.2 M vectors | a rebuild after every seed or merge |

**Recommended settings:**

- HNSW with `m = 16` and `ef_construction = 64` (the defaults), and `halfvec_cosine_ops`.
- `ef_search` 100 for interactive queries and 200 for agents.
- `STORAGE PLAIN` on the column. A 1,024-dimension `halfvec` is about 2,056 bytes, just over the 2 kB TOAST threshold.
  Keeping it inline avoids a TOAST fetch for every distance. S4 measures the effect.

### 3.2 A separate in-process index (compared, not recommended)

The JVM candidates are Lucene's HNSW (`KnnFloatVectorField`, Apache-2.0) and jvector (Apache-2.0). Both are fast, but:

- **A second store.** Neither is transactional with `source_chunks`: a crash between the chunk write and the index
  write leaves the two disagreeing. Backups, restores and merges each need a second path.
- **Filters.** The filter is SQL over sources, findings, places and goals. An in-process index would need copies of
  those fields to pre-filter, or would post-filter and lose recall.
- **Native image.** Both reach for the Panama Vector API (an incubator module) for speed. GraalVM native-image
  supports it poorly, so they fall back to scalar code or need build flags. That puts reflection and metadata risk in
  the one binary.
- **Memory.** About 0.6 GB of vectors and graph would sit on the server's heap rather than in PostgreSQL's shared
  buffers.

What it would win is perhaps 1–3 ms per query instead of 3–10 ms. That gain is irrelevant beside the time to embed the
query (§9). The InMemory twin is an exact in-memory index either way (§10), so testing does not favour it.

## 4. Embedding options under the no-paid-provider rule

### 4.1 Models that fit in 8 GB (all of these fit with room to spare)

| model | licence | params | dim | context | languages | notes |
|---|---|---|---|---|---|---|
| **Qwen3-Embedding-0.6B** | Apache-2.0 | 0.6 B | 1,024 (MRL 32–1,024) | 32 k | 100+ | official GGUF; `--pooling last`; queries take an instruction prefix, documents none. **Recommended** |
| bge-m3 | MIT | 0.57 B | 1,024 | 8 k | 100+ | the proven multilingual baseline; GGUF widely available; CLS pooling |
| multilingual-e5-large-instruct | MIT | 0.56 B | 1,024 | 512 | 100 | 512 tokens truncate a 4,000-char chunk, so it needs windows (D6) |
| multilingual-e5-small | MIT | 0.12 B | 384 | 512 | 100 | fast and small, but old (a 2020 MiniLM base); the same truncation |
| granite-embedding-97m-multilingual-r2 | Apache-2.0 | 0.1 B | 768 | 8 k | 12+, incl. de and fr | strong retrieval for its size; the low-memory option |
| nomic-embed-text-v1.5 | Apache-2.0 | 0.14 B | 768 (MRL) | 8 k | mainly English | fine for English, weaker on de, fr and pl |
| nomic-embed-text-v2-moe | Apache-2.0 | 0.48 B (MoE) | 768 (MRL) | 512 | ~100 | truncation again |
| jina-embeddings-v5-text-small | **CC-BY-NC-4.0** | 0.6 B | | | multilingual | reported best under 1 B on MMTEB, but non-commercial, so not a default the AGPL bundle can recommend |
| EmbeddingGemma-300m | Gemma terms | 0.3 B | 768 | 2 k | 100+ | not an OSI licence, so not a default |

**Why Qwen3-Embedding-0.6B:**

- Its 32k context takes a whole 4,000-character chunk (about 1,000 tokens), so there is no truncation and no second
  chunker.
- It covers German, French and Polish well.
- Its Matryoshka training lets the stored dimension drop to 512 later, at a small loss, if memory demands it.

Jina's own MMTEB figures put it about 3 points behind jina-v5-small (64.3 against 67.0), but jina-v5 is
non-commercial. S0 measures it against bge-m3 and granite-97m on *this* corpus, and the measurement decides (D3).

**Memory.** The Q8_0 weights are about 0.64 GB. With llama-server's context and batch buffers the process stays under
1.5 GB, so it shares the 8 GB budget with a 4–5 GB extractor model from #82.

### 4.2 How the model runs

- **llama-server** is recommended (D4). It is MIT, one binary, with Metal on macOS and CPU or Vulkan on Linux. Started
  with `--embedding --pooling last -ub 2048 -b 2048`, it serves `/v1/embeddings`; the batch size must be at least the
  longest input. It holds one model per process, so it runs as a second process beside a chat model, on its own port.
- **ONNX Runtime on the JVM** (in-process) is not recommended. It needs a JNI native library per platform (about
  30 MB) plus a tokenizer, and HuggingFace `tokenizers` is Rust over JNI too. Both need JNI metadata and relinked
  natives in the binary, which is the native-image risk the build rules avoid. It gains nothing over a local HTTP
  call: the call costs well under a millisecond against 15–40 ms of embedding.
- **Ollama, LM Studio and vLLM** serve the same `/v1/embeddings`, so one plugin covers them all.

### 4.3 The SPI: a `TextEmbedder` kind

`plugin-api` registers kinds through registries on `Plugin.Context` (`Plugin.scala:54-68`: `aiProviders`,
`mediaCollections`, …). A new `textEmbedders: Registry[TextEmbedder]` raises `Spi.current` from 26 to 27. The shape,
in prose:

- **`space: TextEmbedder.Space`** says what the vectors mean: the model id, the weights' SHA-256 (or the provider's
  model revision), the dimension, the pooling, the query and document templates, and whether the outputs are
  normalised. Two embedders with the same `Space` must give interchangeable vectors.
- **`embed(texts: a non-empty batch, role: Query | Document, http: Http^): Either[EmbedFailure, Vector[Embedding]]`**
  returns one vector per text, in order. A failure says which case it is: unreachable, refused, too long, wrong
  dimension or rate-limited.
- **`limits`** gives the most texts per call and the longest text in tokens or characters. The host batches to these
  and paces through the existing `Pacing`.
- **`doctor`** checks reachability and runs a **probe**. The host embeds a fixed probe text and compares the result
  with the vector stored when the space was created (cosine ≥ 0.999). This catches a model swapped behind the same
  URL, which would otherwise mix two spaces without anyone noticing.

**The first-party plugin.** `embed-local` lives in `modules/plugins/ai-http` beside `ai-local` (`LocalPlugin.scala`),
with grants for the configured loopback host only. Its settings are `histmersion.embeddings.local.{url, model, sha256,
dimension, batch, query-template}`, each with an env override. A third-party plugin for a hosted API can use the same
SPI. No first-party provider needs a paid account, and a free-key provider waits until someone asks for one (the
standing rule).

### 4.4 Pinning, dimension, re-embedding

- **The space table.** `embedding_spaces(id, model, weights_sha256, dimension, pooling, templates, probe halfvec,
  created_at, state)`, with `state` one of `building | active | retired`. A partial unique index enforces exactly one
  `active` space.
- **The dimension.** The column is fixed at `halfvec(1024)`, so Flyway owns the one HNSW index:
  - a model with fewer dimensions is zero-padded, which leaves cosine similarity unchanged (a law, §10);
  - a larger Matryoshka model is truncated to 1,024 and renormalised;
  - the host refuses a model above 1,024 dimensions without Matryoshka training (D7).
- **A model change** creates a `building` space, and the job fills it (§6) while queries keep using the active one.
  When the building space covers 100 % of the live digests, one transaction makes it active and the old one retired.
  A later GC deletes the retired rows. While both exist, the table and index are about twice their size (≈ 1.5 GB at
  full scope). Queries always filter on `space = active`, so no query mixes spaces.

## 5. What to embed

| unit | why | key | v1? |
|---|---|---|---|
| **chunk** (`source_chunks`, ≤ 4,000 chars) | the passages that carry the meaning; the same grain as the FTS chunk rank, so the fusion compares like with like | `digest` of heading + body | **yes** |
| **source title + summary** | a source-level signal; covers the 32 sources with no chunks | digest of title + summary | **yes** |
| **finding** claim, with its region and period names | `spots`, the map feed and finding links by meaning | digest of the composed text | S8 |
| **article section**, split at `##`/`###` | "is this written up already?", for planners, agents and chat (#696) | digest per section | S8 |
| candidate abstract | de-duplicating and ranking acquisition candidates (§12.3) | digest of title + abstract | optional, §12.7 |
| article versions, events, places | — | | no: versions are history; events and places are found by name and gazetteer |

**Content addressing.**

- **Columns.** `source_chunks` and `findings` gain `digest bytea GENERATED ALWAYS AS (sha256(convert_to(…, 'UTF8')))
  STORED`. `sha256()` is immutable from PostgreSQL 11 on, so a generated column may use it.
- **The vector table.** `text_embeddings(space smallint, digest bytea, embedding halfvec(1024), PRIMARY KEY (space,
  digest))`.
- **Why digests.** `PostgresSourceRepository` deletes and re-inserts a source's chunks on every body write. A table
  keyed by `(citekey, ord)` with a cascading foreign key would throw away every vector of a source whenever any part of
  its body is patched. With digests:
  - a patch that changes one paragraph re-embeds one chunk;
  - a rename or a merge re-embeds nothing;
  - identical chunks (boilerplate, duplicate editions) share one vector.
- **Garbage.** A digest that no chunk, finding or section references any more is garbage, and the GC deletes it.

**Section bias.** The lexical ranker damps reference and index chunks by ×0.001. The semantic list must apply the same
rule (`heading ~* 'references|bibliography|notes|index|acknowledg'`). The rule moves out of SQL text into one domain
predicate that both rankers use, so they cannot drift apart.

## 6. When: one job for the backfill and the updates

- **Pending is derived.** "A live digest with no row in space S" is a set difference: chunks `LEFT JOIN
  text_embeddings` on `(S, digest)`, where the vector is null. There is no queue table and no trigger, so no event can
  be lost.
- **The job.** A `util.jobs` kind, `embed`, recorded through `JobService` with `progress` notes ("12,400 / 142,339,
  41 min left"). It takes up to `batch` pending digests in digest order (deterministic), calls `TextEmbedder.embed`,
  and writes each batch in one transaction with `ON CONFLICT DO NOTHING`. It stops when nothing is pending.
- **One job for every case.** The same job does the backfill, the follow-up to an ingest, an edit or a merge, and the
  rebuild after a restore. Starting it twice embeds nothing twice (the primary key sees to that), and a crash loses at
  most one batch.
- **What starts it.** After a source body write, an ingest, a merge apply or a restore, the service that wrote asks the
  scheduler for one `embed` run. Requests coalesce: one job at a time per space. A periodic check catches anything
  missed. With no embedder configured the job is never scheduled, and search answers lexically and says so.
- **The HNSW index** is created by the migration on the empty table and grows by insert. A full rebuild (a new space,
  or after a restore) drops and recreates the index once the backfill is done, with `maintenance_work_mem = '1GB'` and
  `max_parallel_maintenance_workers = 3` for that session. A bulk build is faster than one insert at a time.
- **GC** runs at the end of each job and deletes the retired spaces' rows and the unreferenced digests.

## 7. Query design

### 7.1 Modes

`Filter` gains `mode: Search.Mode`, with cases `Lexical`, `Semantic` and `Hybrid`.

- **The default** is `Hybrid` when an embedder is healthy and the active space covers at least 95 % of the live
  digests, and `Lexical` otherwise.
- **Every answer** carries `Search.Answered(mode, reason)`: "hybrid", "lexical: no embedder configured", "lexical:
  index 63 % built", "semantic only: no word matched".
- **`Lexical`** is today's service, unchanged, and a law holds it there (§10).

### 7.2 Filters first, then ranking

1. **Filter.** The existing `where(filter, scope)` decides which sources, and so which chunks, are admissible.
2. **Lexical list.** Today's chunk ranking (`chunks`, by `ts_rank_cd`), restricted to the admissible sources: the top
   `K = 200` chunks.
3. **Semantic list.** The query is embedded once, with the `Query` role and template. An LRU cache keyed by `(space,
   text)` serves repeats. Then one of two paths runs, chosen by a count from the same `where` (one cheap index-only
   count; both thresholds are settings):
   - **exact**, when the admissible set has at most `exact-max = 20,000` chunks (a goal, a period, a tag): a sequential
     `ORDER BY embedding <=> $q` over those rows only. That is about 40 MB of halfvec, roughly 10–20 ms, with recall 1.
   - **ANN** otherwise: HNSW over `space = active` with iterative scans (`relaxed_order`, `ef_search` 100 or 200),
     joined to the admissible chunks, until `K` rows survive or the scan cap is reached.
4. **Fusion.** Reciprocal rank fusion at the **source** level:
   - each list ranks sources by their best chunk; for the semantic list, by the better of the best chunk and the
     title-and-summary vector;
   - a source scores `Σ wᵢ / (k + rankᵢ(source))`, with `k = 60`;
   - ties break by `cited_by_count`, then citekey. This is a total order and matches the InMemory twin's (the
     deterministic-order rule);
   - RRF needs no calibration between `ts_rank_cd` and cosine. The list weights are a setting (default 1:1), and S0
     checks whether the semantic list should weigh more for question-shaped queries.
5. **Page, explain, snippet.**
   - The page is cut after the fusion.
   - Each hit says why it matched (words, meaning or both) and gives its rank in each list.
   - The snippet is `ts_headline` on the best lexical chunk if there is one. Otherwise it is the best semantic chunk's
     heading and opening words, marked "matched by meaning". A sentence-level highlight would need sentence vectors,
     so it is left out.

The fusion and the explanation are a pure domain function, `Search.Fusion.ranked(lists, weights, k)`. The repository
returns two ranked lists of `(citekey, rank)`, and both services call the same function.

**The other operations:**

- `spots`, `facets` and `histogram` keep their meaning: they count what the filter admits. A vector match has no
  natural yes or no, so in `Semantic` or `Hybrid` mode "what the words admit" becomes "the top `N` sources of the
  fused list" (`semantic-cutoff`, default 200). The answer states the cutoff.
- `selection` and `membership` (article coverage) stay **lexical**. A coverage claim must be reproducible and
  explainable, and a nearest-neighbour cut is neither (D9).

### 7.3 Surfaces

- **MCP and agents.** §12.
- **CLI.** These go through the generated client:
  - `histmersion search --mode …`;
  - `histmersion similar <citekey>#<ord> | --text …`;
  - `histmersion embeddings status | run | doctor`, where `status` shows the space, coverage, the pending count, an
    ETA and the probe's result.
- **REST.** Projections of the same operations, as now.
- **Web.**
  - The top search stays lexical on every keystroke.
  - The explore search gets a mode switch and a "matched by meaning" badge.
  - The settings page shows the embedder's status and coverage beside the AI providers (#116).

### 7.4 Latency budget

The owner's rule is that hover and typing respond in ≤ 100 ms. Estimates for the live Mac, warm, to be measured in S0
and S6:

| step | estimate | note |
|---|---|---|
| embed the query (≈ 20 tokens, Qwen3-0.6B Q8, Metal) | 15–40 ms | 40–120 ms on a CPU-only Linux host; 0 ms on a cache hit |
| HNSW top 200, `ef_search` 100, ≈ 0.15 M vectors in shared buffers | 3–10 ms | iterative scan for filtered queries |
| exact path, ≤ 20,000 admissible chunks | 10–20 ms | instead of HNSW |
| lexical list (measured today) | ≈ 8 ms | §1.4 |
| fusion, join, snippet | 10–30 ms | today's source query already does the join and headline |
| **hybrid total** | **≈ 40–90 ms** warm on the Mac | over 100 ms on CPU-only hosts or cold |

**What follows from the budget:**

- **Typing stays lexical.** The quick search answers each keystroke as it does today.
- **The explore search** shows the lexical page at once and merges in the hybrid page when it arrives (a 250 ms
  debounce, or Enter), so no interaction waits on the model.
- **Agents and the CLI** just wait for the hybrid answer.
- **A browser budget test** (as in floor F6) holds the keystroke path to ≤ 100 ms with the embedder on.

## 8. Where it lives (modules and layers)

- **`util.embedding`**, a mechanism with no research words:
  - the newtypes `Embedding` (an opaque vector), `Embedding.Space`, `Embedding.Digest`, `Embedding.Dimension` and
    `Similarity`;
  - the `Embedder` port, which the host implements over the plugin registry, with an `InMemory` (§10);
  - `Fusion` (RRF) and its laws;
  - `EmbeddingJob` over `util.jobs`;
  - `EmbeddingSpaceService` (create, activate, retire, coverage), with an `Implementation` and an `InMemory`;
  - the `halfvec` text codec, an `@atBoundary(BoundaryKind.Sql, …)` file in its infra.
- **`domain.library.search`**:
  - `SemanticIndex` (`semanticList(filter, scope, query, k)`, `similar(item, k)`), with an `Implementation` over
    `Search.Repository` and an `InMemory` over `LibraryState` plus the InMemory embedder;
  - the mode, the fusion call and the explanation, in `SearchService`;
  - the library's embeddable texts: chunks, source summaries and findings.
- **`domain.research`** registers article sections as an embeddable contribution, the way data contributions are
  registered, so the library never names research.
- **plugin-api, plugin-host and plugins/ai-http**: `TextEmbedder` (SPI 27), the host's registry and batching, and
  `embed-local`.
- **One forward migration**:
  - the extension;
  - the two generated digest columns. This rewrites `source_chunks` (about 1 GB) once, in about a minute, inside the
    migration and before the port binds;
  - `embedding_spaces`;
  - `text_embeddings`, with `STORAGE PLAIN`;
  - the HNSW index.

## 9. Cost at live volume

These are estimates, from the volumes in §2 and pgvector's storage layout. S0 replaces them with measurements on a
restored `*_test` copy.

| item | v1 (≈ 144 k vectors) | all (≈ 182 k) | at 512 dims (all) |
|---|---|---|---|
| table (halfvec 1,024 ≈ 2.06 kB, row ≈ 2.2 kB) | ≈ 320 MB | ≈ 400 MB | ≈ 210 MB |
| HNSW index (the vector + ≈ 200 B of layer-0 links per element) | ≈ 330 MB | ≈ 420 MB | ≈ 230 MB |
| digest columns on chunks and findings (32 B each) | ≈ 5 MB | ≈ 6 MB | |
| **disk** | **≈ 0.65 GB** | **≈ 0.8 GB** | **≈ 0.45 GB** |
| HNSW bulk build (`maintenance_work_mem` 1 GB, 3 workers) | 1–4 min | 1–5 min | under 2 min |
| backfill at 2,000–6,000 tokens/s (Qwen3-0.6B, Metal) | ≈ 4.5–13 h | ≈ 5–15 h | the same: the cost is the model's |
| backfill with granite-97m (≈ 5× faster) | ≈ 1–3 h | ≈ 1–3 h | |
| incremental: one large book (2,500 chunks, ≈ 1.6 M tokens) | ≈ 5–13 min, in the background | | |
| incremental: a month's growth (≈ 12 k chunks) | ≈ 30–90 min, in the background | | |
| the model process | under 1.5 GB (Q8 weights ≈ 0.64 GB) | | |
| PostgreSQL memory | the index should stay in `shared_buffers` (2 GB today), where it competes with the 3.5 GB places tables | | 512 dims halves it |
| a query | §7.4: ≈ 40–90 ms hybrid, warm | | |

Doubling the corpus doubles everything above except the query time, which grows roughly with the logarithm of the
corpus size under HNSW.

## 10. Test strategy: laws, an InMemory twin, measured budgets

There are no recorded fixtures. The laws hold for the building blocks and for their composition.

**Fusion** (pure, property-based):

- *Monotone.* Moving a source up in any one list never lowers its fused score, and never drops it below a source it
  was above.
- *Symmetric.* Permuting the lists, with their weights, leaves the order unchanged.
- *Identity.* One list fused alone keeps its own order.
- *Union.* The fused set is exactly the union of the lists. Adding a list removes no source, and a source in no list
  never appears.
- *Total and deterministic.* The result is a total order with the documented tie-breaks, and the same input always
  gives the same output.
- *Bounded.* Every score lies in `(0, Σ wᵢ/(k+1)]`.

**Filters commute with ranking.** On the exact path, for both twins: `ranked(filter, q) == restrict(ranked(open, q),
filter)` up to the page cut. The filters are drawn at random from the proved filter algebra, using `FilterLawSuite`'s
generators.

**Lexical is unchanged.** `sources(filter.mode(Lexical))` equals today's `sources(filter)` for every filter, on both
twins.

**Embedding mechanics:**

- *Content addressing.* Equal text gives equal digests, and rewriting an unchanged body leaves the pending set empty.
- *Idempotence.* Running the job twice embeds nothing the second time.
- *Completeness.* After the job, nothing is pending. After GC, no unreferenced digest is left.
- *Space isolation.* No query reads a row of a space that is not active. Activation is atomic: at every instant exactly
  one space answers.
- *Padding.* Zero-padding preserves cosine similarity, and Matryoshka truncation plus renormalisation gives unit
  vectors.
- *Probe.* The doctor refuses a swapped model. The test simulates the swap with an InMemory embedder on a different
  seed.

**The InMemory twin:**

- `Embedder.InMemory` is a deterministic feature-hashing embedder. Words, folded the way `Words` folds them, are hashed
  into 1,024 signed buckets, and the result is normalised. It is not a mock: its geometry is real (equal texts have
  cosine 1, shared words give positive similarity), so the laws above hold on it.
- `SemanticIndex.InMemory` is exact, brute-force cosine.
- The contract suite runs on both twins. On Postgres it forces the exact path, and it requires the two orders to be
  **equal**, not merely close.

**ANN recall** is a measured budget, not a law. On the restored live copy, the HNSW path's recall@50 against the exact
path must be ≥ 0.95 at the chosen `ef_search`, both filtered and unfiltered. It is run like the other budget runs
(manually, on a quiet machine) and recorded with its parameters.

**Retrieval quality**, measured in S0 and again on every model change:

- **The eval set** comes from the corpus, with no hand labelling. Articles cite sources (`article_links`), so each
  article section's heading plus its first sentence is a query, and the sources it cites are the relevant set.
  Findings give a second set: the local extractor model paraphrases a finding's claim, and the finding's source is the
  relevant item.
- **The measures** are recall@20 and nDCG@10 for lexical, semantic and hybrid. Hybrid must not score below lexical on
  any slice (language, query length) and should clearly beat it on paraphrased queries.

**The live suite** for `embed-local` against a real llama-server is gated on `HISTMERSION_TEST_EMBED_URL` with a
visible skip, like #82's L1. It runs manually or nightly, never in CI.

## 11. Slices: the capability

| slice | delivers | size (lane-days) | lane | depends on |
|---|---|---|---|---|
| **S0** measurement | the eval set from article citations and findings; Qwen3-0.6B vs bge-m3 vs granite-97m; 1,024 vs 512 dims; chunks vs 1,600-char windows; throughput, recall@20, nDCG@10, HNSW size, build time and query latency on a restored `*_test` copy; an ADR fixing the model, the dimension and the grain | 3–4 | D (no JVM: a script against llama-server and a scratch PostgreSQL with pgvector from pixi) | none |
| **S1** runtime | pgvector in `pixi.toml` and the lock; the `runtimes.py` check; `THIRD-PARTY.md`; the test databases | 1–1.5 | D, then one bundle build | none |
| **S2** kernel | the `util.embedding` newtypes, `Fusion` and its laws, the InMemory embedder, the space service and its InMemory | 2–3 | sbt | none |
| **S3** SPI and plugin | `TextEmbedder` (SPI 27); the host's registry, batching and pacing; the probe; `embed-local`; the testkit; the live suite; settings and reference docs | 3–4 | sbt | S2 |
| **S4** store | the migration (extension, digests, spaces, embeddings, HNSW, `STORAGE PLAIN`); the repository; the halfvec boundary codec; the contract suite on both twins | 3–4 | sbt | S1, S2 |
| **S5** job | the `embed` job on `util.jobs`; derived pending; the triggers after writes, ingest, merge and restore; the bulk index rebuild; GC; the space switch; the backfill rehearsed on a restored copy | 3–4 | sbt | S3, S4 |
| **S6** hybrid query | `Search.Mode`; the exact/ANN planner; fusion into `sources`, `spots`, `facets` and `histogram`; the explanation; snippets; `Answered`; the commutation and unchanged-lexical laws; the recall budget run | 4–5 | sbt | S5 |
| **S7** surfaces | the CLI, the web switch and badge, the settings status, the contract snapshots, the user guide, the browser budget test (the MCP side is §12.7) | 3–4 | sbt | S6 |
| **S8** more units | findings in `spots`; article sections (research's contribution) | 2–3 | sbt | S6 |
| **total** | | **≈ 25–32** | | |

**Placement in `post-cutover-roadmap.md`: T3, beside #82.**

- **S0 and S1** need no JVM, so they can take a lane-D slot in weeks 3–6. #82's L1 (a live `ai-local` suite against
  llama-server) needs the same llama-server setup, so the two run together.
- **S2–S7** fit lane B after the MCP redesign's T2, so that the agent side lands on the new research toolset rather
  than being done twice. That means weeks 7–12 at the earliest, alongside or after chat C2–C7.
- **Chat (#696)** is the biggest consumer (§12.2). If chat is wanted first, S2–S6 move ahead of C2.

**Relation to #82.** #82's M2 ("local embeddings") becomes this issue. #82 keeps the extractor trial (M1) and the
citation-intent classifier.

## 12. What it means for the agents and the agentic API

### 12.1 What the agents have today

- **The toolbox.** An agent tool is a typed trait (`AgentTool.Search`, `.Passages`, `.Neighbors`, `.Query`,
  `.Followups`, …) with an `AgentTool.Contribution` that has a `name`, a `description`, an `inputSchema`, its `reads`
  and a `call` (`modules/automation/model/.../agents/AgentTool.scala`). A workflow grants its roles tools by type
  (`AgentDefinition[(GetSource, Passages, …)]`, lent per step by `Toolbox.lent`). The library's and research's tools
  are hand-written in `LibraryAgentTools` and `ResearchAgentTools`.
- **The grants today** (`design/mcp-redesign.md` §1.2): the fixer, rules-reviewer and skeptic have `search`,
  `passages`, `neighbors` and `query`; the planner, filter-inferrer and goal-planner have `search`, `facets` and
  `get_*`; enrich-classify has `facets` and `search`; compile-writer has only `check_edits`. Compile-extractor,
  enrich-findings, enrich-notes, acquisition-ranker and the cold reader have no tools.
- **The redesign.** Its research toolset is `search`, `tally`, `read`, `related`, `passages`, `places`, `sql`, `check`
  and `memory` (§5.1). It deletes the hand-written contributions, and the agent endpoint then serves the same
  `ToolDeclaration`s, narrowed per role and held to the `agents.tools.*` budgets (§6.1). `related` already covers
  disagreement, citations, articles, attestations, figures and events.
- **How agents search today.** By keywords: the skeptic's body says "`histmersion search --q "<claim keywords>"
  --limit 30`" (`agents/article-skeptic.md:41`), then `passages <ck> --q '<term>'` (l. 62). The `Sources` guidance
  warns that an AND must hold within one chunk. A keyword search for disagreement finds only the disagreement that
  happens to use the same words.

### 12.2 New tools, or fold it into the existing ones?

**Recommendation: fold it in, and add no new tool** (decision A1). The redesign's rule R2 is "few tools, grouped in
toolsets". A `semantic_passages` beside `search` and `passages` would hand every agent a choice the server can make
better, and it would put one more description into every turn's prompt.

**Where it goes.**

| tool (redesign) | what changes | today's equivalent until T2 lands |
|---|---|---|
| `search` | `filter.mode: lexical \| semantic \| hybrid` (default as in §7.1); `kind: sources \| findings \| articles` all ranked by the same fusion | `search` gains `mode` |
| `passages` | `q` may now be a *question*: `match: words (default) \| regex \| meaning`. With `meaning`, it returns the top chunks of the given `refs` or `filter`, without a regex or literal | `passages` gains `match` |
| `related` | a new relation `similar`: for a ref (source, chunk `citekey#ord`, finding, article section) or a `text`, the nearest units in the corpus, with the item's own excluded | one `similar` operation (§7.3) |

**Arguments** (A2), beyond the shared filter and `detail`, `budget`, `cursor` and `limit`:

- `q`: the query text, or a `ref` for `related similar`.
- `mode` or `match`, as above.
- `k`: how many units are fused before paging. It is capped by the server (default 50 for agents, 200 at most) and
  never exceeds the shaping budget.
- `min_similarity`: a cosine floor, default none. A threshold is model-specific: 0.5 means different things to Qwen3
  and bge-m3. So it is an expert option, and its description says that. Agents should rely on rank and on the
  "matched by" field instead.
- `weights`: the hybrid weights, as `{words: 1, meaning: 1}`. This is not offered to agents. A role that turns out to
  need it gets it as a grant narrowing (A2), not as a free argument, so a prompt cannot quietly tune ranking.

**Results.** Each hit is one line of Markdown plus structured fields, following the redesign's rule that every tool's
answer equals the operation's own Markdown:

- `citekey`, and `ord` or the passage offset where the hit is a passage;
- the passage text, trimmed to the budget;
- `matched`: `words`, `meaning` or `both`;
- `rank_words` and `rank_meaning`, the fused `score`, and `similarity` (cosine);
- the `space` id, once per answer, not per hit.

Every answer also states its mode and reason ("hybrid", "lexical: index 63 % built").

The scores stay in the output on purpose. They let a reviewer, or a reviewing agent, see that a hit was a weak
neighbour, and they make runs comparable across models (`agent compare`).

### 12.3 Which workflows and roles gain

| workflow / role | today | with semantic search | grant change |
|---|---|---|---|
| **compile-article**: extractor and writer | the extractor reads one source; the writer only checks edits | the planner finds the sources for a section by meaning, not only by its keywords; before writing, "what does the corpus say about X" (§12.4) returns passages across sources, each citable | planner: `search` with `mode`. Writer: none (it writes from the claim table, which stays the evidence) |
| **review-article**: skeptic | keyword searches for counter-claims | for each claim, `passages match=meaning` over the filter returns passages that discuss the same thing in other words, which is the most likely place a disagreement hides. `related similar` on a cited passage finds parallel and opposing passages | skeptic already has `search`, `passages` and `related` in the redesign; they gain the modes |
| **review-article**: rules reviewer and fixer | `passages` by keyword to check a quote | `match=meaning` finds the passage a paraphrase came from, so a "can't find support" verdict means something | none beyond the modes |
| **find-followups / acquisition-sweep**: acquisition ranker | ranks discovered works against a goal by reading titles | **de-duplication**: a candidate whose title and abstract sit very close to an existing source is a probable duplicate or edition, flagged before an acquire item exists. **Relevance**: a candidate's similarity to the goal's sources is a feature for #127's ranking and #131's off-topic check. With 299 k candidates (173 k with abstracts), this is real work: about 45 M tokens, an overnight job of its own, so it is optional | ranker: none (the host computes the feature and passes it in the prompt, scored and labelled) |
| **enrich-source**: findings and classify | findings are extracted, then linked by name and place | a new finding's nearest findings in other sources become **candidate links** (same claim, contradicting claim) that the enrich step lists for review. Classify gets the labels of the source's nearest neighbours as a hint for tags and topics | classify: `search` with `mode` (it has `search`) |
| **contradiction hunting** (`related disagreement`, `contradictions`) | edges recorded by hand or by agents | pairs of highly similar findings from different sources with opposite status or a negation are *candidates* for a disagreement edge, ranked for a human or an agent to confirm | none; a host-side candidate list |
| **goal planning**: goal-planner, filter-inferrer | keyword search, facets | a goal's topic text finds its sources by meaning; the filter-inferrer can say "these 40 sources match in meaning but not in words" | `search` with `mode` |
| **chat with the corpus** (#696) | designed on top of MCP T2 | this *is* its retrieval step: grounding a conversation in passages, each citable. Without it, chat's answers depend on the model's keyword guesses | chat's toolset |
| **artifacts** (#697) | designed on top of chat | an artifact's data comes from the same retrieval, cited | — |

### 12.4 New capabilities it unlocks

- **Related sources and passages.** `related similar` for a source, a chunk, a finding or a section, on the source page
  of the web and in agents.
- **Near-duplicate detection on ingest.** Before a new source is written, its summary and first chunks are compared
  with the corpus. A very close match (another edition, a translation, a preprint) is reported as an ingest warning
  with the citekey, not refused, and the person or agent decides.
- **Topic clusters for goals.** Clustering the source vectors (for example k-means over the summary vectors, run on
  demand) gives "areas of the corpus with many sources and no article" or "goal X has no sources in cluster Y". These
  are inputs to goal planning, shown with their member sources.
- **"What does the corpus say about X"**: a retrieval operation that returns the top passages across sources for a
  question, grouped by source, with scores and the finding each passage supports if one exists. It writes nothing. It
  is the shared retrieval for chat, the compile planner and the person's own questions.
- **Cross-language reach.** A German or French passage answers an English question. The multilingual model makes the
  roughly one chunk in eight that is not in English findable at all.

### 12.5 Guardrails

- **Always cite.** Every semantic hit is a `citekey` plus a passage locator. A tool never returns a summary of passages
  without their citations, and the "what does the corpus say" answer is passages, not prose.
- **Scores stay visible.** `similarity`, the ranks and `matched` stay in the output, and the Markdown shows "matched by
  meaning (0.71)". An agent cannot present a weak neighbour as a strong match without the evidence of that being in its
  own transcript.
- **Similarity is not evidence (no WP:SYNTH).** The writing guide's WP:SYNTH rule (`docs/writing-guide.md` l. 125:
  "do not join source A's claim with source B's claim …") gains a sentence: two passages being semantically close is
  a reason to read both, never a claim that they agree, disagree or discuss the same event. A sentence in an article
  must still be traceable to one source's passage. The rules reviewer's checklist (l. 264) gains a matching item: "no
  claim rests on a similarity score or on 'related' alone".
- **Candidates, not edges.** Duplicate flags, link candidates and contradiction candidates are proposals that the
  existing approval paths (`ProposalEffect`) decide. Nothing is written automatically from similarity.
- **Lexical stays reachable.** `mode=lexical` is always available and is the only mode for coverage (`selection`,
  `membership`), so an article's coverage claim never depends on the embedding model.

### 12.6 Permissions, budget and caching

- **Permission.** Semantic search reads what lexical search reads, so it takes the same `Permission.LibraryRead`.
  Articles' sections take the research read. No new permission is needed. Writing embeddings is the job's, run as a
  system job and not as the caller. Starting a backfill is an admin operation under the jobs permission.
- **The cost of a query.** One embedding call: 15–40 ms on the Mac, and no money (a local model). Agents run many
  searches per step, so:
  - an LRU cache of query vectors keyed by `(space, text)` (a setting, default 2,000 entries, about 4 MB) serves
    repeats within a run and across the steps of a workflow;
  - the result cache keyed by `(filter, mode, generation)` works like the lexical `Remembered` cache;
  - the embedder has a concurrency cap (default 2) so a burst of agent searches cannot starve the backfill or the
    person's own searches. Above the cap, a search falls back to lexical with the reason "lexical: embedder busy"
    rather than waiting.
- **Token budget.** Semantic hits are passages, which are longer than source lines. The existing `agents.tools.*`
  shaping (`result-max-chars` 8,000, `body-chars` 4,000) and the redesign's cursors apply unchanged. `k` is capped so
  that one call stays within the budget. The T0 eval measures whether `mode=hybrid` reduces the number of searches per
  review step, which is the expected saving.

### 12.7 Skills and agent bodies to update

| file | change |
|---|---|
| `skills/histmersion-query/SKILL.md` | when to use `mode=semantic` (questions, paraphrases, other languages) and when lexical (exact terms, names, citekeys, coverage); read the `matched` field |
| `skills/histmersion-compile/SKILL.md` | the extraction phase uses "what does the corpus say about X" to gather sources; similarity is a lead, the claim table is the evidence |
| `skills/review-article/SKILL.md`, `agents/_shared/review-skeptic.md`, `agents/article-skeptic.md` | the counter-claim hunt runs `passages match=meaning` per claim alongside the keyword search; `checked.searches` records the mode |
| `agents/_shared/review-rules.md`, `agents/article-rules-reviewer.md` | the new checklist item (§12.5); use `match=meaning` before declaring a quote unsupported |
| `agents/article-fixer.md`, `agents/_shared/review-fixer.md` | find the supporting passage by meaning before rewriting a claim |
| `agents/article-planner.md`, `agents/goal-planner.md`, `agents/filter-inferrer.md` | search by meaning; report which sources matched only by meaning |
| `agents/enrich-classify.md`, `agents/enrich-findings.md` | the neighbours' labels as a hint and the link candidates, both marked as proposals |
| `agents/acquisition-ranker.md` | the host-supplied similarity and duplicate flags, and how to weigh them |
| `skills/find-followups/SKILL.md`, `skills/trailhead/SKILL.md` | check candidates against the corpus by meaning before queueing |
| `skills/histmersion-ingest/SKILL.md`, `skills/ingest-paper/SKILL.md` | the near-duplicate warning on ingest and what to do with it |
| `docs/writing-guide.md` | the WP:SYNTH sentence and the checklist item (§12.5) |

The canonical copies are edited and the plugin tree is regenerated (`just plugin`, `PluginTreeSuite`). Where the T5
rewrite of the skills (`mcp-redesign.md` §7) has not happened yet, these edits ride along with it, so the skills are
rewritten once.

### 12.8 Slices: the agent side

| slice | delivers | size (lane-days) | depends on |
|---|---|---|---|
| **A0** eval | the T0 eval set gains semantic tasks (paraphrased claims, cross-language questions); a baseline with lexical only | 1 | MCP T0, S0 |
| **A1** tools | `mode` on `search`, `match` on `passages`, `similar` on `related` (or as interim operations if T2 has not landed); the result fields; the caps; contract snapshots | 2–3 | S6, MCP T2 |
| **A2** retrieval | "what does the corpus say about X" as an operation (MCP, CLI, REST); the shared retrieval for chat | 2 | A1 |
| **A3** guardrails and prompts | the writing guide's rule and checklist item; the skills and agent bodies of §12.7; `just plugin`; the prompt-size budgets (`PromptTrimSuite`) re-checked | 2–3 | A1 |
| **A4** proposals | near-duplicate warnings on ingest; finding link candidates in enrich; contradiction candidates; all through the existing approvals | 2–3 | S8, A1 |
| optional **A5** candidates | embedding candidate abstracts (≈ 45 M tokens) and the similarity feature for #127 and #131 | 2 | A1, #127 |
| **total** | | **≈ 9–12** (+2 for A5) | |

A1 and A3 sit in lane B straight after S6. A0 can go with the MCP T0 work, and A4 follows S8.

## 13. Risks

- **Model quality on this corpus** (M). Old OCR, Greek and Latin terms and transliterations may embed poorly. S0
  decides before any code, and the gate is that hybrid never ranks below lexical on the eval set.
- **Backfill time** (L). One or two nights on the Mac, resumable. A smaller model trades quality for hours.
- **Memory pressure** (M). The HNSW index competes with the places tables for `shared_buffers`. The levers are 512
  dimensions or a larger `shared_buffers`, both measured in S0.
- **conda-forge lag** (L). 0.8.6 is enough today, and the PR for 1.0.0 is open. Nothing depends on 1.0.
- **Release ordering** (M). The migration needs the extension. The runtime and the migration ship in one release, and
  the smoke test checks `CREATE EXTENSION vector` on the bundled runtime.
- **A silent model swap** (L). The probe catches it, and the doctor refuses to embed into a mismatched space.
- **Agents over-trusting similarity** (M). The §12.5 guardrails, the visible scores and the reviewer's checklist item
  address it. The T0 eval watches for articles citing "related" passages that do not support the sentence.

## 14. Decisions for the owner

| # | decision | options | recommendation |
|---|---|---|---|
| D1 | Where the vectors live | (a) pgvector in the bundled PostgreSQL · (b) Lucene or jvector in the server | **(a)**: transactional with the chunks, filters stay SQL, one backup, no native-image risk |
| D2 | Is `vector` required? | (a) the migration creates it, and the server does not start without it · (b) optional, with semantic search off where it is missing | **(a)**: the PostgreSQL is always the bundle's; ship the runtime and the migration in one release |
| D3 | The default model | Qwen3-Embedding-0.6B · bge-m3 · granite-97m-multilingual-r2 · (not jina-v5: NC; not EmbeddingGemma: Gemma terms) | **Qwen3-Embedding-0.6B Q8_0**, to be confirmed or overturned by S0 |
| D4 | How the model runs | (a) a plugin calling a user-run llama-server (or Ollama) · (b) the app supervises llama-server as it does PostgreSQL · (c) ONNX in the JVM | **(a)** now; (b) later if running it by hand is a chore; never (c) |
| D5 | Weights in the bundle? | yes (+0.64 GB) · no: a documented download pinned by SHA-256, checked by the doctor | **no** |
| D6 | The grain | whole 4,000-char chunks · ≈ 1,600-char windows inside chunks | **whole chunks**, unless S0 shows windows clearly better (then a window table keyed by digest + offset) |
| D7 | The stored dimension | 1,024 halfvec · 512 (Matryoshka) · 1,024 float4 | **1,024 halfvec**, or 512 if S0 shows ≤ 2 points of nDCG lost |
| D8 | Embeddings in backups | rows excluded and rebuilt after a restore · included | **excluded**; never carried in `.hmx` bundles |
| D9 | The default mode and coverage | hybrid by default when healthy and ≥ 95 % covered, else lexical, stated in every answer; `selection` and `membership` stay lexical | **as stated** |
| D10 | v1 scope | chunks and source summaries first; findings and article sections in S8 | **as stated** |
| D11 | When | S0–S1 on lane D in weeks 3–6; S2–S7 on lane B after MCP T2; ahead of chat C2 if chat is wanted sooner | **as stated**; #82's M2 folds into #865 |
| A1 | New tool or folded in? | (a) `mode`/`match` on `search` and `passages`, `similar` on `related` · (b) a separate `semantic_passages` tool | **(a)**: the redesign's "few tools" rule, and the server picks the mode |
| A2 | Ranking arguments for agents | (a) `q`, `mode`, `k`, an expert `min_similarity`; weights only by grant · (b) everything free, weights included | **(a)**: a prompt cannot quietly retune ranking, and runs stay comparable |
| A3 | The WP:SYNTH rule | add "similarity is a lead, never evidence" to the writing guide and the reviewer's checklist · leave it implicit | **add it**, in the same change that gives agents the modes |
| A4 | What similarity may propose | duplicates on ingest, finding links, contradiction candidates, each through approvals · also write edges automatically above a threshold | **proposals only**; nothing written from similarity alone |
| A5 | Candidate abstracts | embed the ≈ 173 k abstracts for #127 and #131 · leave them out | **after A1, only if #127's ranking work wants the feature**: it costs about one more night of embedding |
| A6 | A busy embedder | fall back to lexical with a stated reason · queue and wait | **fall back**: agents and the UI never block on the model |

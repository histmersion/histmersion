# General knowledge mode: sources, findings and articles without dates or places (#723)

Status: **research, proposal for the owner** (2026-12-23). Read against `origin/next` `47da91f60c` and the automation
on `m9-stack` `5dfd5cc3f8`. Live figures come from read-only `SELECT`s on the live corpus, taken the same day.

The question (#723): apart from dates and places, nothing in the engine is about history. Ingest, findings,
citations and disagreements, articles and their review, goals, automation and the agents' MCP all work on any body of
literature. If a record could carry no period and no place, Histmersion could serve any literature.

**Short answer.** At the level of types and storage, `next` already allows this. Every period and place on a source,
finding, article or goal is optional, in the model, the database, the wire and the note formats (§1.1–§1.3). The
assumption of history sits in five places. (1) The checks report every undated or unplaced record as a defect.
(2) The agents' prompts, the writing guide and the skills describe a mythology and Bronze-Age corpus. (3) The
enrich-source workflow always extracts places and years and always geocodes. (4) The web page opens on a map crossed
with a timeline. (5) Some gaps hide undated records: the histogram leaves them out without a count, and a patch cannot
clear a period. So general mode does not need a schema rewrite. It needs a **library profile** that selects checks,
prompts, workflow steps and the home page, plus a small **per-record "does not apply"** marker. With that marker,
historical libraries get a stronger guarantee than they have today.

## 1. Inventory: where `next` requires or assumes a period or place

Legend: **R** = required, so a record without one is refused. **A** = assumed: accepted, but reported as a defect,
hidden, or described as history. **OK** = already neutral.

### 1.1 Domain types

| place | what | verdict |
|---|---|---|
| `modules/library/model/.../sources/Source.scala:46,48` | `regions: Vector[Source.Region]`, `period: Option[Period]` | OK |
| `Source.scala:80-94` (`folded`) | merge of two periods: left, right or `Choice.Hull`; one side missing → the other | OK; needs a rule for the new marker (§3.1) |
| `Source.scala:240` (`differing`) | a period difference is asked only when both sides are dated | OK |
| `modules/library/model/.../findings/Finding.scala:31-34` | `region`, `point: Option[LatLon]`, `period`, `periodName`, all optional | OK |
| `Finding.scala:45-51` (`placement`), `:53-63` (`samePlace`) | placement and duplicate detection treat missing coordinates as "no evidence", and `samePlace` is `Met` when neither side is placed | OK |
| `modules/research/model/.../articles/Article.scala:35-36` | `regions`, `period: Option[Period]` | OK |
| `Article.scala:376` | `Article.Kind`: `Concept, Myth, Culture, Region, Timeline, Report, Index, Other(word)` | **A**: four of seven kinds are about history or geography |
| `modules/domain-kernel/.../time/Period.scala:6-11` | `Period` with a private constructor, `start ≤ end` | OK (only built when there is a period) |
| `modules/domain-kernel/.../time/Historical.scala:9-17`, `kernel-verified/.../AstronomicalYear.scala:11-15` | `Year`: never 0, −10 000 000 … 1 000 000 | OK for publication years. A finer date (day or month) is not modelled anywhere (owner question Q6) |
| `m9-stack: automation/.../goals/GoalRecordService.scala:78-147` | a goal's period and regions are optional | OK |
| `modules/library/model/.../sources/Patch.scala:75` | `period.orElse(existing.period)`: a patch can **set** a period but never **clear** one, and the wire `Patch.Metadata.clear` (`api/library/sources/Patch.scala:43-52`) has no `Period` | **A**: once a record is dated, it can be undated only by a whole `put` |

### 1.2 Database (`V109__schema.sql`)

| table | column | verdict |
|---|---|---|
| `sources` (l. 2232) | `regions text[] DEFAULT '{}' NOT NULL` (2241), `period int8range` nullable (2243) | OK |
| `findings` (l. 1221) | `region_name`, `geom geometry(Point)`, `period int8range`, `period_name` (1225-1228), all nullable | OK |
| `articles` (l. 784) | `period int8range` nullable (791), `regions text[] NOT NULL DEFAULT '{}'` (792) | OK |
| `goals` (l. 1345) | `regions` (1351), `period` nullable (1352) | OK |
| catalogue: `periods.period NOT NULL` (1730), `places.geom NOT NULL` (1775), `place_*`, `events` | **R**, but these are the gazetteer and catalogue, not research records. General mode leaves them empty | OK |
| `bookmarks`/`notes` `lat`, `lon`, `period_*` (949-962, 1707-1718) | only for the `point`/`period` target kinds | OK |

No `NOT NULL` or `CHECK` makes a research record carry a period or place. `V117` (library placed-finding indexes)
is partial on placed rows, so it is unaffected.

### 1.3 Wire, CLI, MCP, formats

| place | verdict |
|---|---|
| `api/library/sources/Source.scala:53-56` (`regions`, `periodStart`, `periodEnd: Option[Year]`) | OK |
| `api/library/findings/Finding.scala:21-26,40-45` (region, lat, lon, period start, end and name: all `Option`) | OK |
| `api/research/articles/Article.scala:83-85,383-385` | OK |
| `api/library/sources/Patch.scala:23,43-52` (`period: Option[Patch.Span]`; `clear` lacks `Period`/`Regions`) | **A**: see §1.1 |
| Source note frontmatter `library/infra/.../notes/stored/NoteYaml.scala:42-45,69-71,94-98,126-131`: `period_start`/`period_end`/`regions` written only when present | OK |
| Article note `research/infra/.../articles/stored/Yaml.scala:27-49,71-72` | OK |
| `.hmx` lines `library/infra/.../stored/exchange/SourceLine.scala:33,51`, `FindingLine.scala` (`period: Option[Range]`) | OK |
| The MCP catalogue tools (`places`, `events`, `periods`, `geo_when`, `add_place`, `place_*`, `attestations`, `event_*`) | **A**: listed to every session. In a general library they always answer empty |
| `RuntimeTrees.scala:311` (generated plugin/MCP description: "comparative mythology, folklore, Bronze-Age history…") | **A**: the corpus is hard-coded |

### 1.4 Search, filters, facets, histogram

| place | behaviour on undated or unplaced records | verdict |
|---|---|---|
| `library/model/.../search/Filter.scala:29-35` (`places`, `years`, `span`, `box`) | filters apply only when bounded (`PostgresSearchRepository.scala:312-319`), so an open filter returns undated sources | OK |
| `PostgresSearchRepository.scala:340` (`Sort.PeriodStart`: `lower(s.period) NULLS LAST`) | undated sources go last | OK |
| `PostgresSearchRepository.scala:173-213` (`grown`/`spanned`: the histogram and its tree) | `s.period && int8range(NULL,NULL)` is NULL for an undated source, so **an undated source with no dated finding is left out of the histogram, and no "undated: N" count is given**. Undated findings are left out the same way | **A**: the omission is silent |
| `Histogram.scala:52-68` (`time`, `region`, `time,region`, `region,time`) | every grouping is geotemporal | **A**: a general library needs `topic`/`tag`/`status`/`year` groupings (the facets already count these) |
| `search/Search.scala:202-222` (match reasons `InRegion`, `InPeriod`, `AtPlace`, `InBox`) | reasons appear only when the criterion is asked | OK |
| facets (`PostgresSearchRepository.scala:223-225`, region values from `regions ∪ region_name`) | an empty region facet stays empty | OK |
| ranking (`PostgresSearchRepository.scala:193-198, 335-339`: `ts_rank_cd` over the source and its best chunk, then `cited_by_count`) | no geotemporal term | OK |

### 1.5 Map, timeline, web page

| place | verdict |
|---|---|
| `web/shell/Route.scala:71,87`: home route = `Explore` (the map) | **A** |
| `web/setup/Wizard.scala:166-177`: "see what they say on a map and a timeline"; the `Maps` and `Background` steps download gazetteers and base maps; it finishes on "Open the map" (l. 90) | **A** |
| `web/explore/*`, `web/explore/timeline/*`: the map, the timeline, point tiles and panels | **A**: with no geodata they show an empty map over a timeline window that falls back to `ui.time.default-from/to = −3500/−500` (`reference.conf:467`) |
| `web/library/SourceEditor.scala:45,72,111,194` | **A**: "Keep both period endpoints". Once a period is set it cannot be removed, because of §1.1's patch gap. The label says "negative for BCE" |
| `api/research/articles/Article.scala:187-188` (list rows show region chips and a year span) | OK (empty when absent) |
| catalogue pages (`PlacePage`, `EventPage`), media layers, base maps | **A**: meaningless without geodata |

### 1.6 Checks and lints

Registered in `library/model/.../data/LibraryProtocol.scala:135-162`. Defined in `checks/Check.scala:25-28` and
`checks/Shelf.scala:26-27,45-46`, plus the catalogue's placement rules (`library/surface/.../checks/PlacementChecks.scala:71-74`).

| rule | what it flags | in a general library |
|---|---|---|
| `no-period` (order 3) | a source with `period = None` | every source: noise |
| `no-regions` (4) | a source with no regions | every source |
| `undated-findings` (11) | a finding with no period | every finding |
| `unlocated-findings` (12) | a finding with no point and a blank region | every finding |
| `finding-geocode` (26, has a fix) | a named region not yet geocoded | n/a |
| `finding-unplaced` (27, has a fix) | a finding not linked to a gazetteer place | n/a |
| `finding-placeholder` (31) | a placeholder geocode | n/a |

Checks are listings with optional fixes, and nothing else gates on them (no `Check.Rule` is used outside `checks/` and
the protocol). Even in a historical library, these rules cannot tell **"not dated yet"** from **"has no date by
nature"**. A methods paper, a review of radiocarbon calibration, a linguistics handbook: each is flagged forever. Live
corpus (2026-12-23): 483 of 1 442 sources have no period, 110 have no regions, and 103 have neither. 10 860 of 17 601
findings are undated, 4 722 unplaced, and 3 880 have neither. 2 883 findings carry only a `period_name`. 1 651 of
1 707 articles and 210 of 214 goals are undated. The checks cannot be worked down to zero, so they carry little signal
even in today's historical library.

### 1.7 Workflows, prompts, writing guide, skills

| place | assumption |
|---|---|
| `agents/enrich-findings.md:3,15-16,21-30` | "a corpus on comparative mythology, folklore, Bronze-Age history and Indo-European origins". A finding is "ONE claim the source makes about the past: what, where, when". Fields `place`, `placeKind` (site/region/polity/water), `start`/`end` with units BCE/CE/calBP/BP |
| `agents/enrich-classify.md:3,15,25-27` | the same corpus; `regions`; `period` "the deep-time span the source is ABOUT" |
| `agents/article-planner.md:16-33`, `filter-inferrer.md:16`, `goal-planner.md:16`, `acquisition-ranker.md:16` | the same corpus sentence; topics are cultures, myths, regions and timelines |
| `agents/compile-extractor.md:24-30`, `compile-writer.md:44-47` | `date`/`place` per extracted claim; leaving out "another region, period" |
| `agents/article-cold-reader.md:19-38`, `article-skeptic.md:63` | the reader "reads popular history", has no archaeology or linguistics; BP/BCE confusion as a finding kind |
| `docs/writing-guide.md:5,31,53,171,178` | article kinds concept/culture/region/myth/timeline. The evidence table has `date | place` columns. Results are grouped by "period→region" |
| `skills/histmersion-ingest/SKILL.md:3,74-96,111-122` | "a finding without lat/lon … never appears on the map; a source without period … never on the timeline. `lint` flags both" |
| `skills/histmersion-query`, `report`, `lint-wiki`, `trailhead`, `ingest-paper` (14-32 hits each) | worked examples in BCE, with regions and places |
| `m9-stack: library/model/.../workflows/EnrichSource.scala:53` | a fixed `geocode` step |
| `m9-stack: .../workflows/Enrichment.scala:39-40,55-56` | the classify answer's regions and period are merged into the patch |
| `m9-stack: .../workflows/EnrichmentCheck.scala:97-163` | year checks (a century written as a year, outside the source's period, the era unit) |
| `m9-stack: library/surface/.../workflows/enrich/Geography.scala` | gazetteer resolution of each finding's place |
| `research/model/.../articles/Coverage.scala:64-69` | the coverage's "nearby events" lead uses the filter's from/to (empty when unset: OK) |
| `Coverage.scala:52,145-149` | `Drift.Kind.Unplaced` means "a source neither cited nor given a not-used reason", not geography. It is a naming clash to fix while the area is open |

### 1.8 Product wording

`README.md:3-6` ("A research library for the past … on a map crossed with a timeline") and
`docs/user-guide/index.md` (33 user-guide pages mention history, BCE or deep time). The name **Histmersion** is
history-specific (owner question Q5, flagged only).

## 2. Options

### 2.1 Per record: optional period and place

Already true (§1). On its own it gives nothing new: undated records are stored, but every check, prompt and view still
treats them as unfinished history.

### 2.2 Per library: a mode (profile) in the settings

One setting picks a **profile**: `historical` (today) or `general`. The profile decides which checks are served,
which prompt variant and answer schema each role gets, whether enrich-source extracts and geocodes places and years,
which toolsets MCP lists, and what the web page opens on. Records are untouched, and their optional fields stay
optional in both profiles.

### 2.3 Both: the profile plus a per-record "does not apply"

A profile cannot express "this source in my historical library is about no time": a methods paper, a theory book.
Today such a record looks the same as one not yet enriched. A per-record marker with three states makes the two
cases different:

- `Unknown`: not stated yet (today's NULL)
- `NotApplicable`: deliberately none
- `Dated(Period)` (or `Placed`)

### 2.4 How historical libraries keep their guarantees

With §2.3, the historical profile's rules become stricter and finite. `no-period` flags `Unknown` only, so the
historical guarantee is: every source is dated **or explicitly marked as about no time**. That goal can reach zero,
unlike today's 483 that will never go away. The rule set per profile is a fixed table in code (the protocol's
`checks` list gets a `concerns: Set[Coordinate]`), not an allow-list a user edits. The historical profile is the
default, so an existing install changes nothing until the owner marks records.

### 2.5 Deep time and article coverage

- **`int8range` conventions are unchanged.** Signed years, BCE negative, inclusive upper bound read as `upper − 1`
  through the Stainless-proved `Int8Range` encoding (`kernel-verified/.../Int8Range.scala`). The marker is a separate
  column, so no sentinel range is ever stored, and the proved encoding keeps its domain.
- **Coverage** is built from the article's filter (`Coverage.selecting`, `Coverage.scala:90-117`). A filter with no
  span and no places selects by words, tags, topics, authors and status alone, and that already works. Only the
  "nearby events" lead (`Coverage.Nearby`) is geotemporal: the general profile wires `Nearby.none`. In a historical
  library, a span filter still leaves out undated sources, as it must. With the marker, the coverage can say how many
  `Unknown` sources the span could not judge. That count is the one new fact coverage needs.

## 3. Recommended design

**Option 2.3:** a library profile, plus a three-state marker on sources and findings. Articles and goals get no marker:
their period and regions are a scope, not a claim, and absent already means "no scope".

### 3.1 Types (model)

In `domain-kernel`, one generic sum type with no history in its name:

```scala
enum Stated[+A] derives CanEqual:
  case Unknown
  case NotApplicable
  case Given(value: A)
```

- `Source.period: Stated[Period]`, `Source.regions: Stated[NonEmptyVector[Source.Region]]`.
- `Finding.period: Stated[Period]`, `Finding.place: Stated[Finding.Place]`, where `Finding.Place` groups today's
  `region` and `point`. That removes the "point without region" combinations from the type.
- `Option` stays at the wire for clients that ignore the marker. The wire adds `periodNotApplicable` and
  `placeNotApplicable` booleans (`api.library.*`, `Pure` newtypes), and Chimney converts the three states at the
  controllers.
- Merge (`Source.folded`, `Finding.folded`): `Given` beats `Unknown`. `NotApplicable` beats `Unknown`. `Given` vs
  `NotApplicable` is a **question** in the merge plan (a new `Source.Field.Period` answer `Choice.Left/Right`, as for
  conflicting periods today). The fold must be commutative on the marker, since merge decisions sit in the Stainless
  scope.
- `Patch`: `clear` gains `Period` and `Regions` (setting `Unknown`). A separate `notApplicable: Set[Coordinate]` sets
  `NotApplicable`. Asking to clear and set the same field is refused (`Problem.ClearedAndSet`, as today).

The profile, in `util.settings` (config, not data):

```scala
enum LibraryProfile derives CanEqual:
  case Historical, General
```

With a `corpus` description (`Profile.Corpus`, a `Pure` newtype) that the prompts render.

### 3.2 Migration (data-preserving)

`V1xx__stated_coordinates.sql`, after V118 and the plugin-ids column (lane A owns the order):

```sql
ALTER TABLE sources  ADD COLUMN period_na boolean NOT NULL DEFAULT false,
                     ADD COLUMN regions_na boolean NOT NULL DEFAULT false,
  ADD CONSTRAINT sources_period_stated CHECK (NOT (period_na AND period IS NOT NULL)),
  ADD CONSTRAINT sources_regions_stated CHECK (NOT (regions_na AND cardinality(regions) > 0));
ALTER TABLE findings ADD COLUMN period_na boolean NOT NULL DEFAULT false,
                     ADD COLUMN place_na boolean NOT NULL DEFAULT false,
  ADD CONSTRAINT findings_period_stated CHECK (NOT (period_na AND period IS NOT NULL)),
  ADD CONSTRAINT findings_place_stated CHECK (NOT (place_na AND (geom IS NOT NULL OR region_name IS NOT NULL)));
```

Every existing row keeps its value: a dated row stays `Given`, a NULL becomes `Unknown`. No row is rewritten, so the
data check (`migration.md`) sees identical old columns. The bundle and note formats gain optional
`period_na`/`place_na` keys that default to false, so old bundles and notes read as before (#514 is not triggered,
because the carried shape only widens). `findings_flat` gets the two columns.

### 3.3 Operations: REST, MCP, CLI (one implementation each)

| operation | change |
|---|---|
| `put_source`/`patch_source` (+ CLI `source put/patch`) | the marker fields; `clear: [period, regions]`; `--period-na`, `--place-na` on finding add |
| `search` | a new filter criterion `dated: any \| dated \| undated \| not-applicable` (and `placed:` likewise). It goes through the verified `Filter` normalisation (`library/verified/.../search/Filter.scala`), with its law extended |
| `histogram` / `aggregate` | every answer carries `undated: Count` beside its bins (fixes §1.4's silent omission in both profiles). The general profile gets the `topic`/`tag`/`status`/`year` groupings |
| `lint` | serves the profile's rules. Each `Rule` declares `concerns`. The historical profile's geo rules count `Unknown` only |
| `config` / settings | `library.profile`, `library.corpus` readable by every surface (the web reads them from `/api/config`) |
| MCP `tools/list` | the general profile leaves out the catalogue tools: `places` from the `research` toolset, and `save_place`/`save_event` from `curation` (`design/mcp-redesign.md` §5.1). Until the redesign lands, the per-operation tools stay and answer empty |

Each new method goes into the service trait, its `Implementation` and its `InMemory` (the `LibraryState` twin gets
the marker fields), and both run the existing contract suites (`LibraryStoreSuite`, `CheckServiceContract`).

### 3.4 Laws and tests

- `Stated` encoding round-trip: (column, `_na` flag) ↔ `Stated[Period]`. The CHECK constraint holds exactly when the
  decoder succeeds (a pure law, plus a DB suite).
- Fold laws: commutative on the marker; `Given` never lost to `Unknown`; `Given`/`NotApplicable` always raises a
  question.
- Profile laws: the general profile serves no rule whose `concerns` include time or place; the historical profile
  serves exactly today's list (a snapshot); `no-period` on a library where every source is `Given` or
  `NotApplicable` is empty.
- Histogram: `undated + Σ bins ≥ matched` for sources. The `undated` count equals the in-memory twin's count.
- Prompt laws (`PromptTrimSuite`): no history vocabulary (`BCE`, `calBP`, `Bronze-Age`, `gazetteer`, `placeKind`) in
  a role rendered for `General`; the historical rendering is byte-identical to today's apart from the
  `{{corpus}}` substitution, so the review comparisons stay valid.
- Web (Playwright): a fresh general install with zero geodata shows no map request, no tile request, and the Library
  home. A historical install with zero geodata shows the map's empty state, not a blank map.

### 3.5 Workflows and agents' prompts

- **Corpus sentence.** Replace the literal in every `agents/*.md` and in `RuntimeTrees.scala:311` with
  `{{corpus}}`, rendered from `library.corpus`. The historical default is today's sentence, so nothing changes for the
  live install.
- **Profile markers.** Add `<!-- only:historical -->` and `<!-- only:general -->` beside the existing
  `only:interactive|headless|writer` markers. The agent generator (`docs/research-agent-runtimes.md`'s renderer)
  filters on the configured profile, as it already filters on audience. The general variant of `enrich-findings`
  defines a finding as "one claim the source makes" (what, plus an optional quantity or condition), with no
  `place`/`start`/`end`.
- **Answer schemas per profile.** In general, enrich-source's `findings` and `classify` answers have no place or
  period fields, so a model cannot invent them. The workflow skips the `geocode` step and `EnrichmentCheck`'s year
  checks. In the `WorkflowDefinition` this is a `profile` parameter. The steps list is computed once per run and
  recorded in the run, so a profile change never alters a run in flight.
- **Compile and review.** The writing guide splits its kind-specific sections. `concept`, `report`, `index` and
  `other` are shared; `culture`, `region`, `myth`, `timeline` are historical. The evidence table's `date | place`
  columns are historical-only, and the general grouping axis is "hypothesis / method / publication year". The cold
  reader becomes "a curious general reader of popular science and scholarship". `Article.Kind` keeps all its cases
  (existing data). The general profile offers only the shared ones in the UI and to `article-planner`.
- **Skills** (`skills/*`): one rewrite, folded into MCP T5 (skills rewritten once around the toolsets), with the same
  markers.

### 3.6 Web page with zero geodata

| element | `historical` | `general` |
|---|---|---|
| home route | Explore (map × timeline) | Library (sources list) |
| Explore tab, place/event pages | shown; with no dated or placed findings, an empty state ("No findings with a place yet; N undated findings — show them") instead of a blank map | hidden; a deep link to `/explore` lands on Library with a notice |
| timeline | an `undated: N` chip at its end that toggles `dated: undated` | absent; the Research overview shows a histogram by publication year and topic |
| setup wizard | as today | `Maps`/`Background` steps skipped; no gazetteer or base-map download; finishes on "Open the library" |
| source editor | period and regions, each with "Clear" and "Not applicable" | period and regions folded under "More" |
| media layers, event catalogues | as today | media and event plugins off by default |

State is classes and tokens as `web-styling` requires. No new colour literals. The ≤100 ms rule applies to the
undated chip and to the Library home.

### 3.7 Wording and naming

- User guide: the index, getting-started and the exploring section describe "a research library for any body of
  literature", with history as the first worked example. The geotemporal pages say they apply to the historical
  profile. The reference pages gain the profile setting, the new flags and the `dated:` filter.
- Rename `Coverage.Drift.Kind.Unplaced` to `Unaccounted` (a source neither cited nor given a reason), so "unplaced"
  only ever means geography.
- **The name "Histmersion" is history-specific.** Flagged only (Q5). Nothing in this design depends on it.

## 4. Size, order, risks, decisions

### 4.1 Lanes (lane-days, with tests and docs)

| lane | scope | size | depends on |
|---|---|---:|---|
| G1 | `Stated`, migration, model/repo/wire/CLI/MCP, twins, fold and encoding laws, bundles and notes | 4–5 | V118 and plugin-ids migrations first (lane A's order) |
| G2 | profile setting, rule `concerns`, profile rule sets, `/api/config`, reference pages | 2–3 | — |
| G3 | histogram `undated` count, `dated:`/`placed:` filter (verified `Filter` law), patch `clear` for period and regions, extra groupings | 3–4 | G1 for the marker states; the `clear` part can go first |
| G4 | `{{corpus}}`, profile markers in the generator, the general prompt variants and answer schemas, enrich-source branching, writing guide split, `PromptTrimSuite` laws | 4–6 | M9 accepted; MCP T0's eval set to compare historical prompts before and after |
| G5 | web: home route, empty states, the undated chip, the wizard branch, source editor, Playwright | 4–6 | M10 S1/S7 (windows, settings) |
| G6 | MCP toolset filtering by profile | 1 | MCP T1–T2 |
| G7 | user guide and README wording, skills rewrite (no-JVM lane, folded into MCP T5) | 2–3 | MCP T5 for skills |
| | **total** | **20–28** | |

### 4.2 Order relative to the post-cut-over roadmap

Not before the cut-over: parity first, and nothing here is a parity gap. Proposed slots
(`rewrite/post-cutover-roadmap.md` §12):

- **G3's `clear` and the histogram `undated` count** are fixes useful to the historical library today. Lane C,
  weeks 1–2 beside #163/#655 (about 2 days).
- **G1 + G2** in lane A after #121 (weeks 7–8), because lane A owns the migration order.
- **G4** in lane B after MCP T5 (week 7+), so prompts and skills are rewritten once, not twice.
- **G5** in lane C after the board's K4 (weeks 9–11). **G6** with it.
- **G7**: lane D, weeks 7–9.

So general mode is usable around **week 11–12** after the cut-over, without displacing the T2 goals work.

### 4.3 Risks

- **Prompt regression on the live historical research (M).** The `{{corpus}}` substitution must render
  byte-identical historical prompts (a law), and the general variants must not leak into historical runs. Mitigation:
  the prompt law, plus review-comparison runs (`ReviewComparison`) before and after on the same articles.
- **Verified code (M).** The `dated:` criterion touches `library/verified/.../search/Filter.scala`, and the fold rule
  touches merge decisions in Stainless scope. Proofs may need new lemmas. Budget is included in G1 and G3.
- **Two web experiences (M).** Every new page must state its behaviour in both profiles. Mitigation: a Playwright run
  per profile in CI's browser job.
- **Weakened guarantees by misconfiguration (L).** The profile is one closed enum. Rule sets are code, not an editable
  list. The default stays `historical`.
- **Marking work for the owner (L).** 483 undated sources do not become `NotApplicable` by themselves. A one-off
  agent pass (classify: "is this source about a time and place?") that proposes the marks through approvals would do
  it. Not included in the sizes above (2–3 days if wanted).

### 4.4 Owner decisions (with recommendations)

| # | question | recommendation |
|---|---|---|
| Q1 | Per-record marker, per-library profile, or both? | **Both**: the profile changes the defaults; the marker lets a historical library finish its date checks (today 483 sources can never pass `no-period`) |
| Q2 | Where does the profile live: config (`histmersion.conf`) or data (the `instance` row, carried in backups and bundles)? | **Config**, as every other setting. A bundle carries records, not policy. A restore into a fresh install asks the profile in the wizard |
| Q3 | Can one install switch profile later? | **Yes, at any time**. Records are never changed by a switch; only checks, prompts, views and new runs follow it |
| Q4 | Should articles and goals get the marker too? | **No**: their period and regions are a scope; absent already means "no scope" |
| Q5 | Keep "Histmersion" as the product name if it serves any literature? | Flagged, no recommendation: nothing in the design depends on it |
| Q6 | Does general mode need dates finer than a year (a 2023-03 preprint vs its 2024 version)? | **Not now**: publication `year` covers ordering; finer dates would be a separate issue |
| Q7 | Should the general profile ship media and event plugins off by default? | **Yes**: they are place-shaped and would only add empty settings |
| Q8 | Schedule: the two small fixes (patch `clear`, histogram `undated`) in weeks 1–2, the rest weeks 7–12? | **Yes**, as in §4.2 |

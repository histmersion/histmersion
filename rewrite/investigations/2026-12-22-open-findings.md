# Two open findings, explained (2026-12-22)

The re-audit (`milestone-status.md` on `milestone-reaudit`, lines 94 and 238) lists two findings as "to triage": the
place search's different result sets (M8 §70) and the catalogue apply's one failure on a shared transaction seen from
another thread (M8 §62). Both are explained below from the code alone; nothing was built or run. Line numbers are at
`next` (`c3864879f3`) unless marked master (`origin/master`, `411ba5c21f`).

## 1. `/api/places?q=` answers other places than master

**Record.** M8 §70 (`rewrite/m8/acceptance.md:4416`) lists "`/api/places?q=` result sets" among the reads that differ
at restored density, unclassified. The harness's query list is not committed, so which queries differed is not known;
the causes below are found by comparing the two implementations.

**What is the same.** The controller's limits (`places.search-limit = 20`, `limits.max-page = 500`; next
`PlacesControllers.scala:30-43,268-270`, master `PlacesControllers.scala:73-78`), the candidate CTE (label and name
`ILIKE` for three characters or more, the name key below three), the time rule (`windowCte`/`inTimeSql`, next
`PostgresPlaceRepository.scala:143-166`, master `PlaceSql.scala:115-160`: the same predicate), the modern-import
exclusion before `modern-from` (next `PlaceQueries.scala:41-44`, master `ShownBeforeModernSql`, `PlaceSql.scala:199`),
and the decoration query (matched name, names, finding count).

**Classification: (c) three bugs in next, the first of which a user notices (a capability regression in ranking).**

### 1.1 The wrong tier orders the hits (user-visible)

- Next `PlaceQueries.scala:63` orders by `$sourceTierSql`, which is `PostgresPlaceRepository.scala:124-125`:
  `CASE WHEN p.properties->>'method' = 'ohm-import' THEN 1 WHEN … 'agent-drawn' THEN 3 ELSE 2 END`. That is master's
  `PlaceSql.sourceTierSql` (master `PlaceSql.scala:54-59`): the map's rule for which *polity shape* wins when two
  describe the same state (`PlaceGeoQueries.scala:42` uses it correctly).
- Master's search orders by `Geocoder.tierSql` (master `PlaceRepo.scala:304,333`; `Geocoder.scala:75-76`):
  `import_source IS NULL → 0` (the bundled seed), `lpf:% → 1`, `wikidata → 2`, `tgn → 3`, `geonames → 4`, else 5 —
  "the bundled seed before the imported sources (#1064)" (master `PlaceRepo.scala:258-261`). Next has this fragment
  verbatim, privately, in `PostgresGazetteerRepository.scala:44-45`.
- Effect. After "exact label" and "label prefix", master ranks seed, then LPF, Wikidata, TGN, GeoNames; next ranks
  OpenHistoricalMap polities first, every gazetteer row equal (2), agent-drawn sketches last, and falls through to the
  finding count, label length and id. With ~1.28 M places and a page of 20, the cut falls in a different place, so the
  *set* differs, not only the order: for a common name (an "Alexandria", a "Tyre") next shows GeoNames/Wikidata rows
  with short labels and low ids where master showed the seed's and the LPF gazetteers' ancient places. The ancient-world
  seed losing its precedence in the place picker is what a researcher sees.
- The in-memory twin (`PlaceService.scala:393-406`) has no tier at all (exact, prefix, findings, length, id), so the
  contract cannot catch either spelling; `PlaceServiceContract.scala:92-108` uses three seed-only places.

### 1.2 One- and two-character queries use a key the SQL does not

- Next `PlaceQueries.scala:39` keys a short query with `PlaceService.placeKey` (`PlaceService.scala:71-75`): drops
  parenthesised asides, `toLowerCase(Locale.ROOT)` on every script, every non-letter/digit to a space, no Latin fold.
- It is compared with `histmersion_place_key(p.label)` / `(name)` (`PlaceQueries.scala:52,54`), the SQL function in
  `V109__schema.sql:202-209`: folds Latin diacritics and ligatures, lowers **A–Z only**, *drops* apostrophes.
- Master keys the query with `Geocode.key` (master `PlaceRepo.scala:277`; `api/catalogue/Geocode.scala:80-90`), the
  Scala twin of that function. Next has the same twin in `gazetteer/Geocode.scala:35` (`private[gazetteer]`), which
  §70 already corrected to lower A–Z only (`PlaceKeyParitySuite`).
- Effect: a short query with a diacritic (`Ūr`, `Öl`), an apostrophe, or a non-Latin capital (`Ур`) finds nothing on
  next where master finds the key-equal places. Rare, but a lost capability; the twin is self-consistent (it uses
  `placeKey` on both sides), so the contract cannot see it.

### 1.3 `ESCAPE '\'` reaches PostgreSQL as `ESCAPE ''`

- Magnum's `sql` macro builds the text with `StringContext.s` (magnum 2.0.0 `util.scala:65`, `$sc.s(sqlQueryReprs*)`),
  which processes escapes in the literal parts. Master writes `ESCAPE '\\'` (→ `'\'`); every other next repository
  does the same (`PostgresEventRepository.scala:91,111`, `PostgresPeriodRepository.scala:44`). Next's
  `PlaceQueries.scala:47,49,62,80` write `ESCAPE '\'`, which `s` turns into `ESCAPE ''`: no escape character.
- `escapeLike` (`PostgresPlaceRepository.scala:176-180`) still prefixes `\` to `%`, `_` and `\`, so a query holding
  one of them must match a literal backslash and finds nothing (master matches the literal `_`/`%`). Ordinary queries
  are unaffected; this is not the likely source of §70's differences.

### 1.4 Harmless

Master's label-prefix fast path (master `PlaceRepo.scala:291-308`) is missing in next. It returns the same rows (its
order is the full query's order restricted to prefix hits, which outrank all others), so it matters only for the
latency budget; §70 does not list the place search among the missed budgets.

### Proposed fix and tests (no owner decision needed)

1. `PlaceQueries.search`: order by the gazetteer tier, not `sourceTierSql`. Give the tier one home in the places
   feature (e.g. `PostgresPlaceRepository.gazetteerTierSql`) used by both `PlaceQueries` and
   `PostgresGazetteerRepository`, so the two cannot drift again; keep `sourceTierSql` for `PlaceGeoQueries` only.
2. Key short queries with the SQL twin: move `gazetteer.Geocode.key` (or its result type) where places can call it,
   delete `PlaceService.placeKey`'s use in search, and make the in-memory twin key both sides with it.
3. Write `ESCAPE '\\'` at the four sites (or switch the place patterns to `#` like the library's).
4. In-memory twin: add the tier (from `Place.importSource`, already on the record) between "prefix" and "findings".
5. Tests, in `PlaceServiceContract` so both twins run them:
   - "a seed place outranks imported places of the same label": seed (`importSource = None`), `lpf:x`, `wikidata`,
     `geonames` places all labelled `Zzalex`, the GeoNames one with the lowest id and shortest label; expect
     seed, lpf, wikidata, geonames; with `limit = 2` expect exactly the first two. Fails today on PostgreSQL (OHM/
     method tier) and on the twin (no tier).
   - "a short query matches by the gazetteer key": a place named `Ūr`, query `ur` and `Ūr` both find it; a place
     `Ур`, query `Ур` finds it.
   - "a query's `_` and `%` match literally": labels `Zz_a` and `Zzxa`, query `z_a` finds only the first.
   - A pure suite holding `Geocode.key` equal to `histmersion_place_key` already exists (`PlaceKeyParitySuite`); extend
     it with the apostrophe and ligature rows if absent.
6. Re-run §70's restored-density cross-read for `/api/places?q=` afterwards; any remaining difference should be
   ordering among complete ties only (there are none: `p.id` closes the order).

Status (branch `place-search-fix`, commit `4c5747218a`): 1–5 done. The tier lives in
`PostgresGazetteerRepository.tierSql(alias)`; `Geocode.key` is `private[catalogue]` so places can key with it;
`PlaceKeyParitySuite` already holds the apostrophe (`Rus'`) row. The three contract cases failed before the fix (tier
and short key on both twins, the escape on PostgreSQL) and pass after. 6 is not run.

## 2. "A shared transaction belongs to its opening thread" in the catalogue apply

**Record.** M8 §62, "Still open" (`acceptance.md:3976-3978`): one full server run failed `CatalogueReplaySuite`'s
PostgreSQL apply case with `Fault(IllegalStateException, a shared transaction belongs to its opening thread)` from
`applyJobs.start` inside `Scope.supervisedWith`; cause not established. The same message failed
`RealConverterDbSuite` in M8 §55 (`acceptance.md:2914-2925`, stack `Worker.processing → JobService.done →
PostgresTransactor.write → Scope.check`), and §56's investigation (`acceptance.md:3028-3049`) could not reproduce it.

**Classification: (c) a bug — in the GraalVM JIT's `ScopedValue`, which our carrier used — already explained and
fixed on `next`; the ledger and ADR 0073 were not updated.**

### What happened

- §62 was recorded in `c9d9c6f52c` (2026-12-17 03:00). Fifty minutes later `2b53fa1744` ("Carry the shared transaction
  in a thread-local, not a ScopedValue", 03:53) names both failures: once Graal compiles `ScopedValue`'s lookup, a
  virtual thread can read the binding another virtual thread made on the same carrier, and the opener can lose its own.
  A standalone program saw 10–30 % foreign bindings on GraalVM CE 25.5/25.6 and none on C2, C1, the interpreter,
  Temurin 25 or a native image. Isolated runs stay below the compile threshold; a full run is hot — which is exactly the
  "fails only in the full run" pattern of §55 and §62.
- The test shape matches. `CatalogueReplaySuite.scala:976-992` runs `applyJobs.run()` in a fork and calls
  `applyJobs.start` on the scope's own thread. `start` writes through `runs.start` (an ordinary `transactor.write`,
  `MergeApplyJobs.scala:71`), while the fork's `process` (`MergeApplyJobs.scala:146-199`) is inside
  `MergeApply.applyFile`'s `atomically`. With the leaking `ScopedValue`, `start`'s thread saw the fork's binding,
  `PostgresTransactor.write` took the `Some(scope)` branch (`PostgresTransactor.scala:43-45`), and `Scope.check`
  refused because the lock is held by the opener (`:126-128`). `RealConverterDbSuite` is the same with the worker in
  place of `start`.
- Now: both carriers use `util.database.Ambient` (`Ambient.scala:4-16`), a plain `ThreadLocal` set around the
  outermost `atomically` and removed in `finally`. `PostgresTransactor.Context.current` (`PostgresTransactor.scala:115-116`)
  and `SharedMemory.current` (`SharedMemory.scala:14`) are `Ambient`s; no `ScopedValue` remains in main code (the
  only `ThreadLocal`s are `Ambient`, `ServerLog.scala:75` and `Tracing.scala:8`). Persistence design §2.1
  (`rewrite/design/persistence.md:61-67`) records the change and why.
- Reproduction: `SharedTransactionScopeSuite.scala:64-98` pairs openers and outsiders over `Exchanger`s so a bound
  opener parks while an unbound fork runs on the shared carriers (memory 16 × 4000, database 2 × 3000); per the commit
  both failed before and pass after. `AmbientSuite` covers the binding's lifetime.

### Can it recur?

- **The same way: no**, as long as the carrier is a `ThreadLocal`. A `ThreadLocal` is per virtual thread, never
  inherited (it is not an `InheritableThreadLocal`, and Ox does not copy thread-locals), and `binding` always restores
  or removes it in `finally`, so a pooled carrier keeps nothing. With it, `bound == Some(scope)` implies this thread set
  it inside `scope.owner.lock()` (`PostgresTransactor.scala:77-86`), so the thread check can no longer fire on a
  correct program; it remains only as a tripwire.
- **Weak spots that remain:**
  1. *The regression test is JIT-dependent.* It reproduces only on the Graal JIT once hot; on C2 or in a native image it
     passes with or without the fix. Nothing stops a future change from putting `ScopedValue` back (an ADR still
     describes it, see 3).
  2. *A fork inside an atomic block escapes it silently.* `Scope.fork` requires `NotGiven[ReadTx]`
     (`Scope.scala:56`), but the atomic block deliberately receives no transaction capability (design §2.1), so
     `transactor.atomically { … Scope.fork(service.write(…)) … }` compiles; the fork has no binding and runs its own
     transaction — outside the scope's rollback, and blocking on row locks the opener holds while the opener waits on
     `join` (a self-deadlock). No main file does this today (no file both forks and calls `.atomically`/`.readOnly`),
     but nothing makes it impossible.
  3. *Stale records.* ADR 0073 still says the carrier is a `ScopedValue` and that structured children "inherit the
     scoped binding" (`docs/adr/0073-ambient-shared-transactions.md:16,44-45`); §62's "Still open" and the re-audit
     still list the finding as unexplained.

### Proposed fix and tests (no owner decision needed)

1. **Ban the carrier that failed, deterministically.** An architecture rule (beside the existing arch4s rules in
   `project/enforcement`) refusing `java.lang.ScopedValue` in main code, with a compiled canary; this holds on every JVM,
   unlike the stress suite. If Ox's `ForkLocal` is built on `ScopedValue` in the pinned Ox (to check), ban it too.
2. **Make "fork inside a shared scope" impossible at run time by construction.** Keep one per-thread marker in the
   kernel (`domain.kernel.database`, which `util.runtime` already imports for `ReadTx`), set and cleared by
   `Ambient.binding` alongside the slot; `Scope.fork` and its siblings (`Scope.scala:56-89`) throw
   `IllegalStateException("a fork cannot run inside a shared transaction")` when it is set. Contract test on both twins:
   `atomically { Scope.fork(…) }` is refused and the scope rolls back; a fork *outside* still opens its own transaction.
   This turns persistence.md's "a transaction is never used from a fork" into a checked fact for the ambient case too.
   It is a new guard, but it enforces the existing design rule rather than changing one.
3. **Keep the stress suite** (it is the only end-to-end reproduction on the JIT the tests run on), and record in
   `rewrite/m12/oracle-inventory.tsv:2028` that its two carrier cases are the reproduction of this defect, not an
   oracle to remove.
4. **Update the records** in one commit: ADR 0073 (carrier is `Ambient`'s `ThreadLocal`; forks inherit nothing; why,
   pointing at persistence.md §2.1), M8 §62 "Still open" → explained by `2b53fa1744`, and the re-audit's two "to
   triage" lines. Optionally report the `ScopedValue` miscompilation upstream to GraalVM with the standalone program the
   commit describes (it is not in the repository).

Status (branch `place-search-fix`): 2 and 4 are done (`domain.kernel.database.SharedScope`, marked by
`Ambient.binding`, refused by `util.runtime.Scope` for `fork`, `every` and `retrying`; the contract case runs on both
twins in `SharedTransactionScopeSuite`, beside `SharedScopeSuite`, `AmbientSuite` and `RuntimeSuite` cases; ADR 0073,
persistence.md §2.1 and M8 §62 updated; the re-audit's `milestone-status.md` is not on `next`). 1 is an enforcement
change and lands as its own pull request, below. 3 is unchanged (`oracle-inventory.tsv` lists the suite at line 2041).

### Proposed enforcement change (its own pull request into `next`)

Not made on the fix branch: it touches `modules/enforcement-rules/` and `modules/enforcement-canaries/`, which change
only in an enforcement-only pull request (AGENTS.md, "Where the rules live"). It adds a rule and loosens none, so both
integrity jobs pass.

Checked first: no source in `modules/`, `project/` or `tools/` names `ScopedValue` or `InheritableThreadLocal` today.
Ox's `ForkLocal` in the pinned Ox (1.1.2, `project/enforcement/Versions.scala`) is built on its own `ForkLocalMap`, not
on `ScopedValue` (`javap -c` of `ox/ForkLocal.class` in `core_3-1.1.2.jar`), and `ox.` is already E-THREAD outside
`util.runtime`, so it needs no entry.

1. `modules/enforcement-rules/src/main/scala/com/histmersion/enforcement/rules/Rule.scala`, a new case after `Thread`:

   ```scala
   case Carrier extends Rule("E-CARRIER", "rewrite/design/persistence.md §2.1")
   ```

2. `modules/enforcement-rules/src/main/scala/com/histmersion/enforcement/rules/Ban.scala`, a new entry in `Ban.all`
   after the `Rule.Thread` one. A `Ban` has no test-source exemption, so it holds in main and test code alike; neither
   needs either class:

   ```scala
   Ban(
     Rule.Carrier,
     List("java.lang.ScopedValue", "java.lang.InheritableThreadLocal"),
     List("java.lang.ScopedValue.", "java.lang.InheritableThreadLocal."),
     "carries a binding into other threads: a shared transaction is carried by util.database.Ambient's ThreadLocal, which no fork inherits (ADR 0073)",
     nowhere,
     entryPointsExempt = false
   )
   ```

   `InheritableThreadLocal` is in it because the argument that the thread check can no longer fire on a correct
   program rests on the binding never being inherited; the ban makes that a compiled fact rather than an observation.

3. Canaries, one directory per part as `CanarySuite` requires ("every rule has a canary and every canary names a
   rule"; each must fail with E-CARRIER only):

   - `modules/enforcement-canaries/canaries/compile/E-CARRIER/util-database-model/Carrier.scala`

     ```scala
     package com.histmersion.util.database.canary

     final class Carrier:
       def bound(): Boolean = ScopedValue.newInstance[String]().isBound
     ```

   - `modules/enforcement-canaries/canaries/compile/E-CARRIER/util-database-model/lambda/Carrier.scala`

     ```scala
     package com.histmersion.util.database.canary

     final class Carrier:
       def bound(names: List[String]): List[Boolean] = names.map(_ => ScopedValue.newInstance[String]().isBound)
     ```

   - `modules/enforcement-canaries/canaries/compile/E-CARRIER/util-runtime-model/Inherited.scala` (the one area
     E-THREAD exempts is not exempt here; it needs no lambda case, the lambda canary above covers the rule)

     ```scala
     package com.histmersion.util.runtime.canary

     final class Inherited:
       def slot(): InheritableThreadLocal[String] = new InheritableThreadLocal[String]()
     ```

4. `rewrite/enforcement.md`: E-CARRIER joins the list of typed rules covered inside written lambdas (§3, after
   E-THREAD), and the table of §5.6 gains the row

   `| A shared transaction's binding never crosses threads | ADR 0073 | M-RULES E-CARRIER (java.lang.ScopedValue, java.lang.InheritableThreadLocal, main and test) | compile | — |`

Proof for the pull request: `enforcement-rules/testOnly *`, `enforcement-canaries/testOnly *` (the three canaries fail
with E-CARRIER only), and a forced compile of every part, which shows nothing names either class.

## Owner decisions

None required. Both fixes restore master's behaviour (1) or enforce an already-agreed design rule (2). The one judgment
call the owner may want to see is 2.2's run-time fork guard, since earlier lanes noted "no guard is changed"; it only
refuses a pattern the design already forbids.

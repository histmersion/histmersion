package com.histmersion
package server

import com.histmersion.api.automation.queue.QueueAdd
import com.histmersion.api.automation.queue.QueueItem
import com.histmersion.api.json.NewtypeCodecs.given
import com.histmersion.util.json.RawJson
import hearth.kindlings.jsoniterjson.Json
import com.histmersion.util.json.RawJson.*

import hearth.kindlings.optics.syntax.*

import com.histmersion.domain.automation.worklists.QueueRows

import com.histmersion.domain.research.articles.ArticleFixtures

import com.histmersion.domain.library.sources.SourceFixtures

import com.histmersion.domain.media.assets.AssetFixtures
import com.histmersion.domain.media.assets.NewFigure

import com.histmersion.domain.catalogue.places.PlaceFixtures

import com.histmersion.domain.catalogue.events.*
import com.histmersion.domain.catalogue.evidence.*

import com.histmersion.api.{Dataset, GeoPoint, TimeSpan}
import com.histmersion.config.*
import com.histmersion.domain.*
import com.histmersion.api.library.Confidence
import com.augustnagro.magnum.*
import ox.supervised

import java.io.ByteArrayInputStream
import java.net.URI
import java.net.http.{HttpClient, HttpRequest, HttpResponse}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import javax.sql.DataSource
import scala.jdk.CollectionConverters.*
import com.histmersion.domain.automation.goals.GoalRepo
import com.histmersion.util.data.exchange.BundleRepo
import com.histmersion.db.*
import com.histmersion.api.automation.Queue
import com.histmersion.api.catalogue.{EventPut, HistoricalPeriod, Period, Place}
import com.histmersion.api.exchange.{MergePlan, MergeResolutions}
import com.histmersion.api.library.{Citekey, Edge, Finding, Source, Title}
import com.histmersion.api.catalogue.{Latitude, Longitude, Year}
import com.histmersion.api.research.Article
import com.histmersion.domain.automation.Goal
import com.histmersion.api.catalogue.Attestation
import com.histmersion.config.DbConfig
import com.histmersion.config.BackupsConfig
import com.histmersion.config.BundlesConfig
import com.histmersion.config.ConverterConfig
import com.histmersion.config.AcquireConfig
import com.histmersion.config.InitConfig
import com.histmersion.config.RuntimeConfig
import com.histmersion.config.BasemapConfig
import com.histmersion.config.Environment
import com.histmersion.config.UserPaths
import com.histmersion.config.ServerConfig
import com.histmersion.util.database.Transactor
import com.histmersion.api.aliases.InstanceInfo
import com.histmersion.domain.library.sources.Citekeys
import com.histmersion.domain.catalogue.periods.PeriodService
import com.histmersion.domain.catalogue.events.BEventRow
import com.histmersion.api.catalogue.EventSummary
import com.histmersion.domain.catalogue.evidence.AttestationService
import com.histmersion.util.data.exchange.BundleFormat
import com.histmersion.util.database.TestPermits.given
import com.histmersion.util.database.TestCreators.given
import com.histmersion.util.database.TestCreators
import com.histmersion.lint.{tolerated, LintRule}

/** What data management answers over HTTP, on a crafted pair of collections ("work" and "home"), recorded on the code
  * before data management moved into its own area: the whole bundle of work and the part changed since a moment (every
  * entry, every line); work's bundle imported into an empty collection (the result and every row it wrote); home, which
  * imported work once, merging work's bundle after both went on (changed findings, a renamed citekey, a paragraph both
  * edited, a deleted event, a deleted goal): the plan, the decisions, the apply job's result, the merges, the ledger
  * and every row home holds afterwards; a backup of work restored into an empty database (every table the same), the
  * backups list and its pruning; the lint report of every rule and the safe fixes on a copy; every source's and
  * article's Markdown note; About's counts and storage.
  *
  * Record ids are random, so a uid is written as the record it names (`source:<citekey>`, …), an instance id as the
  * collection's name, a timestamp as `TS`, and a size the disk decides as `N`. `HISTMERSION_UPDATE_ORACLE=1` rewrites
  * the files. Skipped without HISTMERSION_TEST_DB_URL or the PostgreSQL client tools.
  */
@tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
class DataOracleSuite extends DbSuite with db.Bounded:
  private val testDb = TestDb.url
  private val pgBinDir: Option[String] =
    def has(dir: String) = List("pg_dump", "pg_restore").forall(b => Files.isExecutable(Path.of(dir).resolve(b)))
    sys.env.get("HISTMERSION_PG_BIN_DIR").filter(d => d.nonEmpty && has(d))
  override def munitIgnore: Boolean = testDb.isEmpty || pgBinDir.isEmpty
  override val munitTimeout = scala.concurrent.duration.Duration(10, "min")

  private val oracleDir = Path.of("modules/server/src/test/resources/oracle/data")
  private val update = sys.env.get("HISTMERSION_UPDATE_ORACLE").contains("1")

  private val tmp = Files.createTempDirectory("histmersion-data-oracle")
  private lazy val base = AppConfig.load()
  private lazy val chunk = base.limits.chunkChars
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private lazy val scratch = ScratchDatabases("histmersion_s6o", base.db.modify(_.url).setTo(DbConfig.Url(testDb.get)))

  override def afterSuite(): Unit =
    if testDb.isDefined then scratch.dropAll()

  // ── the servers ────────────────────────────────────────────────────────────────────────────

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def cfgFor(name: String): AppConfig =
    base
      .modify(_.db)
      .setTo(base.db.modify(_.url).setTo(scratch.urlOf(s"histmersion_s6o_${name}_test")))
      .modify(_.backups)
      .setTo(
        base.backups
          .modify(_.dir)
          .setTo(BackupsConfig.Dir(tmp.resolve(s"$name-backups").toString))
          .modify(_.pgBinDir)
          .setTo(BackupsConfig.PgBinDir(pgBinDir.getOrElse("")))
          .modify(_.keep)
          .setTo(BackupsConfig.Keep(2))
      )
      .modify(_.bundles)
      .setTo(base.bundles.modify(_.dir).setTo(BundlesConfig.Dir(tmp.resolve(s"$name-bundles").toString)))
      .modify(_.converter)
      .setTo(base.converter.modify(_.spoolDir).setTo(ConverterConfig.SpoolDir(tmp.resolve(s"$name-spool").toString)))
      .modify(_.acquire)
      .setTo(base.acquire.modify(_.spoolDir).setTo(AcquireConfig.SpoolDir(tmp.resolve(s"$name-acquire").toString)))
      .modify(_.init)
      .setTo(base.init.modify(_.auto).setTo(InitConfig.Auto(false)))
      .modify(_.runtime)
      .setTo(base.runtime.modify(_.dataDir).setTo(RuntimeConfig.DataDir(tmp.resolve(s"$name-data").toString)))
      .modify(_.basemap)
      .setTo(base.basemap.modify(_.dir).setTo(BasemapConfig.Dir(tmp.resolve(s"$name-basemap").toString)))

  /** The servers' environment: a home and a cache directory of the suite's own (the cache holding a gazetteer folder),
    * so nothing of the machine's own directories reaches the record.
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private val system: SystemContext =
    val home = tmp.resolve("home")
    val cache = tmp.resolve("cache")
    Files.createDirectories(home)
    val _ = Files.writeString(
      Files.createDirectories(cache.resolve("histmersion").resolve("gazetteer")).resolve("extract.ndjson"),
      "{}\n",
      UTF_8
    )
    val env = Environment(
      Map(
        Environment.VariablesKey("HOME") -> Environment.VariablesValue(home.toString),
        Environment.VariablesKey("XDG_CACHE_HOME") -> Environment.VariablesValue(cache.toString)
      )
    )
    SystemContext(java.time.Clock.systemUTC(), env, UserPaths(env, UserPaths.OsName("")))

  private def withServer[A](name: String)(body: String => A): A =
    supervised {
      val b = Composition
        .server(cfgFor(name), ServerConfig.Host("127.0.0.1"), ServerConfig.Port(0), OfflineConverter(), system = system)
        .start()
      try body(s"http://127.0.0.1:${b.port}")
      finally b.stop()
    }

  private val http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()
  private def bytes(url: String): Array[Byte] =
    val r = http.send(HttpRequest.newBuilder(URI.create(url)).build(), HttpResponse.BodyHandlers.ofByteArray())
    assertEquals(r.statusCode, 200, String(r.body, UTF_8).take(500))
    r.body
  private def get(url: String): String = String(bytes(url), UTF_8)
  private def send(req: HttpRequest.Builder): String =
    val r = http.send(req.build(), HttpResponse.BodyHandlers.ofString())
    s"${r.statusCode} ${r.body}"
  private def postBytes(url: String, body: Array[Byte]): String =
    send(
      HttpRequest
        .newBuilder(URI.create(url))
        .header("content-type", "application/octet-stream")
        .POST(HttpRequest.BodyPublishers.ofByteArray(body))
    )
  private def postJson(url: String, body: String): String =
    send(
      HttpRequest
        .newBuilder(URI.create(url))
        .header("content-type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(body))
    )
  private def ok(answer: String): String =
    assert(answer.startsWith("200 "), answer.take(800))
    answer.drop(4)

  // ── the crafted pair ───────────────────────────────────────────────────────────────────────

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def src(
      ck: Citekey,
      title: Title,
      year: Year,
      findings: List[Finding.Claim] = Nil,
      edges: List[(Citekey, Edge.Kind)] = Nil,
      body: Option[Source.OcrMarkdown] = None,
      summary: Option[Source.Summary] = None,
      status: Source.Status = Source.Status.Current
  ): Source =
    Source(
      ck,
      title,
      (List("Doe, Jane")).map(api.library.AuthorName.apply),
      None,
      Some(year),
      None,
      status,
      List(Source.Topics("bronze age")),
      List(Source.Regions("Anatolia")),
      List(Source.Tags("zz-oracle")),
      None,
      summary,
      None,
      None,
      None,
      None,
      ocrMarkdown = body,
      findings = findings.zipWithIndex.map { (claim, i) =>
        Finding(
          Finding.Id(s"$ck#${i + 1}"),
          ck,
          claim,
          Some(Finding.Region("Anatolia")),
          Some(GeoPoint(Longitude(34.6 + i), Latitude(40.0))),
          Some(Period(Year(-1400), Year(-1200))),
          Some(Finding.PeriodName("LBA")),
          List(Finding.Tags("oracle")),
          Some(Confidence.High)
        )
      },
      edges = edges.map((dst, kind) => Edge(ck, dst, kind))
    )

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def site(
      id: Place.Id,
      label: Place.Label,
      name: Place.Name.Value,
      lon: Longitude,
      lat: Latitude
  ): Place.Input =
    Place.Input(
      Place(
        id,
        label,
        Place.KindValue(domain.catalogue.Place.Kind.Site),
        Some(Place.Geometry(s"""{"type":"Point","coordinates":[$lon,$lat]}""")),
        Some(Period(Year(-1650), Year(-1180)))
      ),
      List(Place.Name(name))
    )

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def png(n: Byte): NewFigure.Bytes =
    NewFigure.Bytes(Array[Byte](0x89.toByte, 'P', 'N', 'G', 13, 10, 26, 10, n, n, n))

  /** Work's records: sources with findings, edges (one to a source nobody has), a body and a renamed citekey; two
    * articles; a goal; a place, a period and an event at the place; figures and a link; an attestation; work items.
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def craftWork(ds: DataSource): Unit =
    Transactor(ds).write(BundleRepo.setLabel(Some(InstanceInfo.Label("work"))))
    SourceFixtures.upsert(
      ds,
      src(
        Citekey("zzalpha2001_storm"),
        Title("The Storm God"),
        Year(2001),
        findings =
          List(Finding.Claim("the storm god of Hatti is Tarhunna"), Finding.Claim("Hattusa burned around 1180 BC")),
        edges = List(
          Citekey("zzbeta2005_kingdom") -> Edge.Kind.References,
          Citekey("zzunknown1900_lost") -> Edge.Kind.References
        ),
        body = Some(Source.OcrMarkdown("Alpha body. Tarhunna rules the storm. " * 20)),
        summary = Some(Source.Summary("as written at work"))
      ),
      chunk
    )
    SourceFixtures.upsert(
      ds,
      src(
        Citekey("zzbeta2005_kingdom"),
        Title("The Kingdom"),
        Year(2005),
        findings = List(Finding.Claim("a kingdom in central Anatolia")),
        status = Source.Status.Contested
      ),
      chunk
    )
    SourceFixtures.upsert(ds, src(Citekey("zzgamma1903_old"), Title("An Old Book"), Year(1903)), chunk)
    val _ = SourceFixtures.rename(
      ds,
      domain.library.Citekey("zzgamma1903_old"),
      Citekeys.RenameToNewRaw("zzgamma1903_prolegomena")
    )
    val _ = ArticleFixtures.put(
      ds,
      Article(
        Article.Slug("zz_storm"),
        Article.Title("Storm gods"),
        Article.KindValue("concept"),
        Article.Body("Intro [[zzalpha2001_storm]].\n\nMiddle.\n\nEnd.")
      )
    )
    val _ = ArticleFixtures.put(
      ds,
      Article(
        Article.Slug("zz_storm"),
        Article.Title("Storm gods"),
        Article.KindValue("concept"),
        Article.Body("Intro [[zzalpha2001_storm]].\n\nMiddle part.\n\nEnd.")
      )
    )
    val _ = ArticleFixtures.put(
      ds,
      Article(
        Article.Slug("zz_kingdom"),
        Article.Title("Kingdoms"),
        Article.KindValue("culture"),
        Article.Body("One [[zzbeta2005_kingdom]].\n\nTwo.")
      )
    )
    val _ = transact(ds)(
      GoalRepo.put(domain.automation.Goal.Slug("zz_goal"), Goal.Put(Goal.Title("Know the storm gods")))
    )
    val _ = transact(ds)(
      GoalRepo.put(
        domain.automation.Goal.Slug("zz_goal_gone"),
        Goal.Put(Goal.Title("A goal deleted later"))
      )
    )
    val _ = PlaceFixtures.upsertPlaces(
      ds,
      List(
        site(
          Place.Id("zz_site"),
          Place.Label("Storm hill"),
          Place.Name.Value("Storm hill"),
          Longitude(34.6),
          Latitude(40.0)
        )
      ),
      Dataset.Local
    )
    val _ = PeriodService(Transactor(ds), TestCreators.clock)
      .write(
        List(
          HistoricalPeriod(
            HistoricalPeriod.Id("zz_period"),
            HistoricalPeriod.Label("Storm period"),
            Some(HistoricalPeriod.Authority("oracle")),
            Period(Year(-1400), Year(-1200))
          )
        ),
        Dataset.Local
      )
    EventFixtures.put(
      ds,
      BEventRow.Id("zz_event"),
      EventPut(
        EventSummary.Label("A storm at the hill"),
        EventSummary.Kind("battle"),
        TimeSpan(Some(Year(-1300)), None, None, Some(Year(-1290))),
        placeId = Some(Place.Id("zz_site"))
      )
    )
    EventFixtures.put(
      ds,
      BEventRow.Id("zz_event_gone"),
      EventPut(
        EventSummary.Label("An event deleted later"),
        EventSummary.Kind("battle"),
        TimeSpan(Some(Year(-1250)), None, None, None)
      )
    )
    val _ = AssetFixtures.add(
      ds,
      domain.library.Citekey("zzalpha2001_storm"),
      List(
        NewFigure(NewFigure.Name("fig1.png"), NewFigure.Mime("image/png"), png(1), None, None),
        NewFigure(NewFigure.Name("fig2.png"), NewFigure.Mime("image/png"), png(2), None, None)
      )
    )
    val _ = AttestationService(Transactor(ds), TestCreators.clock)
      .create(
        Attestation.Put(
          Citekey("zzalpha2001_storm"),
          Attestation.TargetType("place"),
          Attestation.TargetId("zz_site"),
          quote = Some(Attestation.Quote("Alpha body")),
          charStart = Some(Attestation.CharStart(0)),
          charEnd = Some(Attestation.CharEnd(10))
        )
      )
    val _ = QueueRows.add(
      ds,
      api.automation.queue.Docket.Tasks,
      QueueAdd(QueueItem.Text("check the storm god"), topic = Some(QueueItem.Topic("oracle")))
    )
    val _ = QueueRows.add(
      ds,
      api.automation.queue.Docket.Log,
      QueueAdd(QueueItem.Text("crafted the oracle"), topic = Some(QueueItem.Topic("oracle")))
    )
    val _ = QueueRows.add(
      ds,
      api.automation.queue.Docket.Acquire,
      QueueAdd(QueueItem.Text("Doe, The Lost Book (1900)"), topic = Some(QueueItem.Topic("oracle")))
    )

  /** After home imported work once, both go on. */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def editBoth(work: DataSource, home: DataSource): Unit =
    // changed findings at work: one claim rewritten, one added
    SourceFixtures.upsert(
      work,
      src(
        Citekey("zzalpha2001_storm"),
        Title("The Storm God"),
        Year(2001),
        findings = List(
          Finding.Claim("the storm god of Hatti is Tarhunna of Arinna"),
          Finding.Claim("Hattusa burned around 1180 BC"),
          Finding.Claim("a third claim, work's")
        ),
        edges = List(
          Citekey("zzbeta2005_kingdom") -> Edge.Kind.References,
          Citekey("zzunknown1900_lost") -> Edge.Kind.References
        ),
        body = Some(Source.OcrMarkdown("Alpha body. Tarhunna rules the storm. " * 20)),
        summary = Some(Source.Summary("edited at work"))
      ),
      chunk
    )
    // the same summary edited at home: a conflict
    val _ = SourceFixtures.patch(
      home,
      domain.library.Citekey("zzalpha2001_storm"),
      Source.Patch(summary = Some(Source.Summary("edited at home"))),
      chunk
    )
    // a renamed citekey at work
    val _ = SourceFixtures.rename(
      work,
      domain.library.Citekey("zzbeta2005_kingdom"),
      Citekeys.RenameToNewRaw("zzbeta2005_hittites")
    )
    // one paragraph both edited
    val _ = ArticleFixtures.put(
      work,
      Article(
        Article.Slug("zz_storm"),
        Article.Title("Storm gods"),
        Article.KindValue("concept"),
        Article.Body("Intro [[zzalpha2001_storm]].\n\nMiddle part, at work.\n\nEnd.")
      )
    )
    val _ = ArticleFixtures.put(
      home,
      Article(
        Article.Slug("zz_storm"),
        Article.Title("Storm gods"),
        Article.KindValue("concept"),
        Article.Body("Intro [[zzalpha2001_storm]].\n\nMiddle part, at home.\n\nEnd.")
      )
    )
    // edits in different places of the other article: a clean three-way merge
    val _ =
      ArticleFixtures.put(
        work,
        Article(
          Article.Slug("zz_kingdom"),
          Article.Title("Kingdoms"),
          Article.KindValue("culture"),
          Article.Body("One (work) [[zzbeta2005_kingdom]].\n\nTwo.")
        )
      )
    val _ =
      ArticleFixtures.put(
        home,
        Article(
          Article.Slug("zz_kingdom"),
          Article.Title("Kingdoms"),
          Article.KindValue("culture"),
          Article.Body("One [[zzbeta2005_kingdom]].\n\nTwo (home).")
        )
      )
    // a deleted event and a deleted goal at work
    val _ = EventFixtures.delete(work, BEventRow.Id("zz_event_gone"))
    val _ = Transactor(work).write(GoalRepo.deleteIn(domain.automation.Goal.Slug("zz_goal_gone")))
    // something new at work
    SourceFixtures.upsert(
      work,
      src(Citekey("zzdelta2020_new"), Title("A New Book"), Year(2020), findings = List(Finding.Claim("new at work"))),
      chunk
    )
    val _ = QueueRows.add(
      work,
      api.automation.queue.Docket.Tasks,
      QueueAdd(QueueItem.Text("a task work added"), topic = Some(QueueItem.Topic("oracle")))
    )

  // ── normalisation ──────────────────────────────────────────────────────────────────────────

  private val UuidRe =
    "\\b[A-Z]-[0-9a-f]{8}\\b|[0-9a-f]{64}|[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}".r
  private val TimeRe =
    "\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}:\\d{2}(?:\\.\\d+)?(?:Z|[+-]\\d{2}(?::?\\d{2})?)?".r
  private val StampRe = "\\d{8}T\\d{6}Z(?:-\\d+)?".r

  /** The day a record was added: the local calendar day the suite runs on. */
  private val AddedRe = "(\"added(?:Date|_date)\" : )\"\\d{4}-\\d{2}-\\d{2}\"".r
  private val PlanRe = "plan [0-9a-f]{8}\\b".r
  private val ShortRe = "(?<![-\\w])[0-9a-f]{8}(?![-\\w])".r

  /** uid → the record it names, in every database the suite made. */
  @tolerated(LintRule.G58Raw, "pending G58 (SQL text only through the codecs)")
  private def names(dss: List[(String, DataSource)]): Map[String, String] =
    val queries = List(
      "SELECT uid::text, 'source:' || citekey FROM sources",
      "SELECT uid::text, 'finding:' || id FROM findings",
      "SELECT uid::text, 'article:' || slug FROM articles",
      "SELECT v.uid::text, 'version:' || a.slug || '@' || v.version FROM article_versions v JOIN articles a ON a.uid = v.article_uid",
      "SELECT uid::text, 'asset:' || coalesce(citekey, '') || '/' || name FROM assets",
      "SELECT uid::text, 'event:' || id FROM events",
      "SELECT uid::text, 'goal:' || slug FROM goals",
      "SELECT uid::text, 'place:' || id FROM places",
      "SELECT uid::text, 'period:' || id FROM periods",
      "SELECT uid::text, 'queue:' || list || ':' || text FROM queue_items",
      "SELECT uid::text, 'attestation:' || citekey || ':' || target_id FROM attestations",
      "SELECT uid::text, 'tombstone:' || kind FROM tombstones",
      "SELECT alias_uid::text, 'alias-of:' || uid::text FROM uid_aliases"
    ).map(q => sql"${SqlLiteral(q)}")
    def run(ds: DataSource, q: Frag): List[(String, String)] =
      scala.util.Try(connect(ds)(q.query[(String, String)].run().toList)).getOrElse(Nil)
    val records = dss.flatMap((_, ds) => queries.flatMap(run(ds, _)))
    val instances =
      dss.flatMap((n, ds) => run(ds, sql"SELECT id::text, 'x' FROM instance").map((id, _) => id -> s"instance:$n"))
    val merges = dss.flatMap((n, ds) =>
      run(ds, sql"SELECT id::text, 'x' FROM merges ORDER BY created_at").zipWithIndex.map { case ((id, _), i) =>
        id -> s"merge:$n#${i + 1}"
      }
    )
    (records ++ instances ++ merges).distinctBy(_._1).toMap

  /** The volume the suite's directories live on, as the storage report names it (`DiskStore.volume`: the FileStore's
    * name, "/System/Volumes/Data (/dev/disk3s5)" on a Mac, "/ (/dev/root)" on a CI runner): the machine decides it.
    */
  private lazy val tmpVolume = s"\"${Files.getFileStore(tmp)}\""

  private def normalise(text: String, names: Map[String, String]): String =
    val roots = List(tmpVolume -> "\"VOLUME\"", tmp.toString -> "TMP", sys.props("user.home") -> "HOME")
    val t1 = roots.foldLeft(text)((t, r) => t.replace(r._1, r._2))
    val t2 = UuidRe.replaceAllIn(
      t1,
      m =>
        scala.util.matching.Regex
          .quoteReplacement(names.getOrElse(m.matched, if m.matched.length != 36 then m.matched else "UUID"))
    )
    val t3 = AddedRe.replaceAllIn(TimeRe.replaceAllIn(t2, "TS"), "$1\"DAY\"")
    ShortRe.replaceAllIn(PlanRe.replaceAllIn(StampRe.replaceAllIn(t3, "STAMP"), "plan PLAN"), "SHORT")

  /** Sizes, durations and free space the disk and the clock decide. */
  private val Measured =
    Set(
      "bytes",
      "files",
      "durationMs",
      "elapsedMs",
      "tookMillis",
      "ageSeconds",
      "totalBytes",
      "freeBytes",
      "lastBackupAgeSeconds"
    )

  /** A line's revision and a bundle file's digest: hashes over its uids and clocks. */
  private def digest(key: String): Boolean = key.toLowerCase.matches(".*(rev|hash)(_?(after|before))?")

  /** A dump's digest: pg_dump writes the moment it ran into the archive. */
  private val DumpDigest = "\"sha256\"\\s*:\\s*\"[0-9a-f]{64}\"".r

  private def json(text: String, names: Map[String, String]): String =
    def walk(j: Json): Json =
      j.arrayOrObject(
        j,
        a => Json.fromValues(a.map(walk)),
        o =>
          Json.fromFields(o.toList.map { (k, v) =>
            if Measured(k) && v.isNumber then k -> Json.fromString("N")
            else if digest(k) && v.isString then k -> Json.fromString("DIGEST")
            else k -> walk(v)
          })
      )
    RawJson.parse(text) match
      case Right(j) => normalise(walk(j).sortedKeys.spaces2, names)
      case Left(_)  => normalise(text, names)

  /** Every entry of a bundle: its name and size; a line file's lines; a blob by its digest; the manifest without the
    * moment it was made and its id.
    */
  private def bundleText(bundle: Array[Byte], names: Map[String, String]): String =
    val in = java.util.zip.GZIPInputStream(ByteArrayInputStream(bundle))
    val out = StringBuilder()
    @scala.annotation.tailrec
    def loop(): Unit =
      val header = in.readNBytes(512)
      if header.length == 512 && header.exists(_ != 0) then
        val name = String(header.take(100), UTF_8).takeWhile(_ != 0)
        val prefix = String(header.slice(345, 500), UTF_8).takeWhile(_ != 0)
        val size = java.lang.Long.parseLong(String(header.slice(124, 136), UTF_8).trim.takeWhile(_ != 0), 8)
        val data = in.readNBytes(size.toInt)
        val _ = in.skip((512 - size % 512) % 512)
        val path = if prefix.isEmpty then name else s"$prefix/$name"
        if path == "manifest.json" then
          val m = RawJson.parse(String(data, UTF_8)).fold(e => fail(e.toString), identity)
          val kept = m.mapObject { o =>
            val top = o.filterKeys(k => k != "createdAt" && k != "bundleId")
            top("files").fold(top)(f =>
              top.updated("files", f.mapArray(_.map(_.mapObject(_.filterKeys(_ != "sha256")))))
            )
          }
          out ++= s"== $path\n${json(kept.noSpaces, names)}\n"
        else if path.endsWith(".ndjson") then
          val lines = String(data, UTF_8).linesIterator.toList
          out ++= s"== $path (${lines.size} lines)\n"
          lines.foreach(l => out ++= json(l, names).linesIterator.mkString(" ") + "\n")
        else out ++= s"== $path ${data.length} bytes\n"
        loop()
    loop()
    out.toString

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G58Raw, "pending G58 (SQL text only through the codecs)")
  private def rows(ds: DataSource, names: Map[String, String]): String =
    val leftOut = Deps.data.backups.flatMap(_._2.rowsLeftOut).map(t => s"$t").toSet
    val tables = connect(ds)(
      sql"""SELECT table_name::text FROM information_schema.tables WHERE table_schema = 'public'
            AND table_type = 'BASE TABLE' ORDER BY 1""".query[String].run().toList
    ).filterNot(leftOut.contains)
    tables
      .map { t =>
        val rs =
          connect(ds)(sql"""SELECT to_jsonb(x)::text FROM "${SqlLiteral(t)}" x""".query[String].run().toList)
        val normed = rs.map(r => json(r, names).linesIterator.map(_.trim).mkString(" ")).sorted
        if t == "flyway_schema_history" then s"## $t ${normed.size} rows"
        else if normed.size > 200 then
          s"## $t ${normed.size} rows, ${BundleFormat.sha256Hex(normed.mkString("\n").getBytes(UTF_8)).value.take(16)}"
        else (s"## $t ${normed.size} rows" :: normed).mkString("\n")
      }
      .mkString("", "\n", "\n")

  private def compare(name: String, actual: String): Unit =
    val file = oracleDir.resolve(name)
    if update then
      Files.createDirectories(oracleDir)
      val _ = Files.writeString(file, actual, UTF_8)
    else
      assert(Files.exists(file), s"$file is missing; write it with HISTMERSION_UPDATE_ORACLE=1")
      assertNoDiff(actual, Files.readString(file, UTF_8))

  private def awaitApply(url: String, job: String, left: Int = 600): String =
    val j = get(s"$url/api/merge/apply/$job")
    if j.contains("\"done\"") || j.contains("\"failed\"") || left == 0 then j
    else { Thread.sleep(100); awaitApply(url, job, left - 1) }

  private def field(json: String, name: String): String =
    s""""$name"\\s*:\\s*"([^"]*)"""".r.findFirstMatchIn(json).map(_.group(1)).getOrElse(fail(s"no $name in $json"))

  test("bundle, import, merge, backup and restore, checks, the mirror's notes and storage, as recorded"):
    val work = scratch("work")
    val home = scratch("home")
    val copy = scratch("copy")
    val restored = scratch("restored")
    val fixed = scratch("fixed")
    craftWork(work)
    val all = List("work" -> work, "home" -> home, "copy" -> copy, "restored" -> restored, "fixed" -> fixed)

    // home imports work once: the shared history
    val first = withServer("work")(url => bytes(s"$url/api/bundle"))
    withServer("home")(url => ok(postBytes(s"$url/api/bundle/import", first)))
    val since = connect(work)(
      sql"SELECT to_char(now() AT TIME ZONE 'UTC', 'YYYY-MM-DD\"T\"HH24:MI:SS.US\"Z\"')".query[String].run().head
    )
    Thread.sleep(20)
    editBoth(work, home)

    // ── the bundles of work, its import into an empty collection ──
    val (whole, part, lint, lintFixed, notes, about) = withServer("work") { url =>
      val w = bytes(s"$url/api/bundle")
      val p = bytes(s"$url/api/bundle?since=$since")
      val l = get(s"$url/api/lint")
      val n = List("zzalpha2001_storm", "zzbeta2005_hittites", "zzgamma1903_prolegomena", "zzdelta2020_new")
        .map(ck => s"== source $ck\n${get(s"$url/api/sources/$ck/export")}") ++
        List("zz_storm", "zz_kingdom").map(s => s"== article $s\n${get(s"$url/api/articles/$s/export")}")
      (w, p, l, "", n.mkString("\n"), get(s"$url/api/about"))
    }
    val imported = withServer("copy")(url => ok(postBytes(s"$url/api/bundle/import", whole)))

    // ── home merges work's bundle ──
    val (plan, planMd, applied, mergeList, mergeShow, ledger, session) = withServer("home") { url =>
      val up = ok(postBytes(s"$url/api/bundle/upload", whole))
      val sha = field(up, "sha256")
      val p0 = ok(postJson(s"$url/api/merge/plan", s"""{"bundle":"$sha"}"""))
      val open = RawJson
        .parse(p0)
        .toOption
        .flatMap(_.cursor.downField("issues").focus)
        .flatMap(_.asArray)
        .getOrElse(Vector.empty)
        .flatMap(i =>
          i.cursor
            .downField("id")
            .as[String]
            .toOption
            .filter(_ => i.cursor.downField("decision").focus.forall(_.isNull))
        )
      val resolutions =
        s"""{"resolve":[${open.map(id => s"""{"issue":"$id","decision":"keep-right"}""").mkString(",")}]}"""
      val s = ok(
        send(
          HttpRequest
            .newBuilder(URI.create(s"$url/api/merge/sessions/$sha"))
            .header("content-type", "application/json")
            .PUT(HttpRequest.BodyPublishers.ofString(resolutions))
        )
      )
      val p1 = ok(postJson(s"$url/api/merge/plan", s"""{"bundle":"$sha","resolutions":$resolutions}"""))
      val decided = RawJson.decode[MergeResolutions](resolutions).fold(e => fail(e.toString), identity)
      val template = MergeResolutions.Text.template(
        RawJson.decode[MergePlan](p1).fold(e => fail(e.toString), identity),
        decided
      )
      val md = template.value + "\n" + ok(
        send(
          HttpRequest
            .newBuilder(URI.create(s"$url/api/merge/resolutions"))
            .header("content-type", "text/plain")
            .POST(HttpRequest.BodyPublishers.ofString(template.value))
        )
      )
      val hash = field(p1, "planHash")
      val job =
        ok(postJson(s"$url/api/merge/apply", s"""{"bundle":"$sha","planHash":"$hash","resolutions":$resolutions}"""))
      val done = awaitApply(url, field(job, "job"))
      val ml = get(s"$url/api/merges")
      val id = field(ml, "id")
      (p1, md, done, ml, get(s"$url/api/merges/$id"), get(s"$url/api/merges/ledger?limit=1000"), s)
    }

    // ── a backup of work restored into an empty database; the backups kept ──
    val (backups, restoredResult) =
      val (dump, list) = withServer("work") { url =>
        val b1 = ok(postJson(s"$url/api/backup", ""))
        val bs = (1 to 2).map(_ => ok(postJson(s"$url/api/backup", ""))).toList
        (field(bs.last, "file"), (b1 :: bs).mkString("\n") + "\n" + get(s"$url/api/backups"))
      }
      Files.createDirectories(tmp.resolve("restored-backups"))
      val _ = Files.copy(tmp.resolve("work-backups").resolve(dump), tmp.resolve("restored-backups").resolve(dump))
      (list, withServer("restored")(url => ok(postJson(s"$url/api/restore", s"""{"file":"$dump"}"""))))
    val n = names(all)
    val sameAsWork = rows(work, n) == rows(restored, n)

    // ── the safe fixes, on a copy of work ──
    val fixedResult = withServer("fixed") { url =>
      ok(postBytes(s"$url/api/bundle/import", whole))
      ok(postJson(s"$url/api/lint/fix", ""))
    }
    def shaOf(b: Array[Byte]) = BundleFormat.sha256Hex(b)
    val issueNames = RawJson
      .parse(plan)
      .toOption
      .flatMap(_.cursor.downField("issues").focus)
      .flatMap(_.asArray)
      .getOrElse(Vector.empty)
      .flatMap { i =>
        val c = i.cursor
        for
          id <- c.downField("id").as[String].toOption
          label <- c
            .downField("right")
            .downField("label")
            .as[String]
            .toOption
            .orElse(c.downField("left").downField("label").as[String].toOption)
        yield id -> s"${id.take(1)}-issue:$label"
      }
      .toMap
    val names2 = issueNames ++ names(all) ++ Map(
      shaOf(whole).value -> "BUNDLE-WHOLE",
      shaOf(first).value -> "BUNDLE-FIRST",
      shaOf(part).value -> "BUNDLE-PART"
    )

    compare(
      "bundle.txt",
      s"# work, whole\n${bundleText(whole, names2)}# work, since the shared history\n${bundleText(part, names2)}"
    )
    compare("import.txt", s"# the result\n${json(imported, names2)}\n# the rows\n${rows(copy, names2)}")
    compare(
      "merge.txt",
      s"# the session\n${json(session, names2)}\n# the plan\n${json(plan, names2)}\n# the resolution file and how it reads back\n" +
        s"${json(planMd, names2)}\n# applied\n${json(applied, names2)}\n# merges\n${json(mergeList, names2)}\n" +
        s"# the merge\n${json(mergeShow, names2)}\n# the ledger\n${json(ledger, names2)}\n# home's rows\n${rows(home, names2)}"
    )
    compare(
      "backup.txt",
      s"# backups\n${backups.linesIterator.map(l => DumpDigest.replaceAllIn(json(l, names2), "\"sha256\" : \"DIGEST\"")).mkString("\n")}\n# restored\n${json(restoredResult, names2)}\n" +
        s"# every row of the restored database is work's: $sameAsWork\n"
    )
    compare(
      "lint.txt",
      s"# every rule\n${json(lint, names2)}\n# the safe fixes on a copy\n${json(fixedResult, names2)}\n"
    )
    compare("notes.txt", normalise(notes, names2))
    val aboutJson = RawJson.parse(about).fold(e => fail(e.toString), identity)
    val kept = Json.obj(
      "counts" -> aboutJson.cursor.downField("counts").focus.getOrElse(Json.Null),
      "jobs" -> aboutJson.cursor.downField("jobs").focus.getOrElse(Json.Null),
      "storage" -> aboutJson.cursor.downField("storage").focus.getOrElse(Json.Null)
    )
    compare("storage.txt", json(kept.noSpaces, names2) + "\n")
    assert(sameAsWork, "the restored database differs from work")

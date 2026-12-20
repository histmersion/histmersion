package com.histmersion
package server

import api.data.exchange.{Bundle as WireBundle, Merge, MergeHistory as WireHistory}
import api.library.Citekey as WireCitekey
import api.library.sources.Put as WireSourcePut
import api.research.articles.Article as WireArticle
import api.research.articles.Slug as WireSlug
import domain.automation.worklists.{MergeFollowUps, PostgresQueueRepository, QueueService}
import domain.catalogue.gazetteer.GazetteerService
import domain.kernel.creator.Creator
import domain.kernel.database.Transactor
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.{Citekey, WritingControllers}
import domain.library.acquisition.{AssessmentService, PostgresAssessmentRepository}
import domain.library.citations.{Articles, CitationService, Cited, PostgresEdgeRepository}
import domain.library.formatting.MarkdownParser
import domain.library.sources.{Body, PostgresSourceRepository, Samples, Source, SourceService}
import domain.media.assets.Bytes
import domain.research.articles.{
  Article,
  ArticleService,
  FormattingService,
  PatchControllers,
  PostgresArticleRepository,
  PutControllers,
  ResearchReferrer,
  Slug,
  WritingService
}
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import server.data.IdentityContribution
import util.data.backup.Backup
import util.data.exchange.{
  Bundle,
  BundleEncoding,
  BundleService,
  Carried,
  History,
  HistoryControllers,
  ImportedBundles,
  ManifestEncoding,
  MergeApply,
  MergeApplyJobs,
  MergeControllers,
  MergeEncoding,
  MergeHistory,
  MergePlanner,
  MergePlans,
  MergeRule,
  PlanQuestions,
  PostgresHistoryRepository,
  Report,
  Resolution,
  Session,
  StoredApplyJournal,
  StoredBundles,
  StoredPlans,
  YamlResolution
}
import util.data.maintenance.Permit
import util.database.{DatabaseSettings, Schema, SharedMemory, Writes}
import util.identity.{Ids, Origin, OriginService, PostgresOriginRepository, Record}
import util.jobs.{JobsControllers, JobService, MergeApplyRuns, PostgresJobRepository}
import util.runtime.{Live, Scope}
import util.storage.{Files, Location, Root}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Clock, Duration, Instant, ZoneId, ZoneOffset}
import java.util.{Random, UUID}
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}
import java.util.zip.GZIPInputStream

import scala.annotation.tailrec
import scala.concurrent.duration.Duration as ScalaDuration

final class ResearchApplyReplaySuite extends FunSuite:
  import CatalogueContributionSuite.{fixture, Twin, World}

  override val munitTimeout: ScalaDuration = ScalaDuration(5, "min")

  private val codec = BundleEncoding.withManifests(ManifestEncoding())
  private val decisions = MergeOracleFixture().settings
  private def bundleSettings: Bundle.Settings = Bundle.Settings(
    Root("bundles"),
    Duration.ofDays(1),
    Bundle.PageSize(2),
    Bundle.Chunk(4096),
    Bundle.Bytes(10485760L),
    Bundle.Bytes(1048576L),
    Bundle.Bytes(1048576L)
  )
  private def accepted[A](value: Either[Problems, A]): A = value.fold(problems => fail(problems.toString), identity)

  private def section(heading: String): String =
    val lines = DataOracle.resource("research/exchange.txt").linesIterator.toVector
    val start = lines.lastIndexOf(heading)
    assert(start >= 0, heading)
    lines.drop(start + 1).takeWhile(!_.startsWith("# ")).mkString("\n")

  test("the research apply matches master through owner writes, real imports and a persistent job"):
    given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
    given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
    given Granted.SettingsRead = Granted.SettingsRead(Principal.Local)
    given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
    given Creator = Creator.Unattributed(Creator.Surface.Rest)
    val requests = DataReplay.requests("ResearchOracleSuite")
    def response(index: Int): Json = DataOracle.json(String(DataReplay.expected(requests(index)).body.toArray, UTF_8))
    val moment = AtomicReference(Instant.parse("2026-01-02T03:04:05Z"))
    val clock = new Clock:
      def instant(): Instant = moment.get()
      def getZone(): ZoneId = ZoneOffset.UTC
      override def withZone(zone: ZoneId): Clock = Clock.fixed(instant(), zone)
    val offered = AtomicReference(Vector.empty[UUID])
    val drawn = AtomicInteger(0)
    val ids = new IdSource:
      def next[E](): Id[E] =
        Id.of[E](
          offered
            .getAndUpdate(_.drop(1))
            .headOption
            .getOrElse(UUID.nameUUIDFromBytes(s"research-apply-${drawn.incrementAndGet()}".getBytes(UTF_8)))
        )
    val fixtureSite = Samples.site.modify(_.clock).setTo(clock).modify(_.ids).setTo(ids)
    def transactor(world: World^): Transactor = world.postgres.getOrElse(fail("database replay"))
    def settings(world: World^): DatabaseSettings = world.database.getOrElse(fail("database replay"))
    def origin(world: World^): Id[Origin] =
      accepted(OriginService(transactor(world), PostgresOriginRepository()).here()).id
    def at(here: Id[Origin]): SourceService.Site = fixtureSite.modify(_.origin).setTo(here)
    def sources(world: World^, here: Id[Origin]): SourceService = SourceService(
      transactor(world),
      PostgresSourceRepository(),
      at(here),
      Source.Referrer.Registry(Vector(ResearchReferrer(PostgresArticleRepository(), clock)))
    )
    def articles(world: World^): ArticleService = ArticleService(transactor(world), PostgresArticleRepository())
    def writer(world: World^, here: Id[Origin]): WritingService =
      val source = sources(world, here)
      val article = articles(world)
      WritingService(
        WritingService.Site(
          article,
          source,
          CitationService(
            transactor(world),
            PostgresEdgeRepository(),
            CitationService.Site(source, Articles.none, Cited.Graph.Depth(1), Cited.Graph.Depth(3))
          ),
          FormattingService(FormattingService.Site(article, source, MarkdownParser.tables, clock)),
          Article.Rationale.Chars(500),
          ids,
          here,
          clock
        )
      )
    def queue(world: World^, here: Id[Origin]): QueueService =
      QueueService(transactor(world), PostgresQueueRepository(), Carried.Site(clock, ids, here))
    def bindings(world: World^, here: Id[Origin]) = Vector(
      BundleWiring.automation(
        transactor(world),
        world.transaction,
        sources(world, here),
        articles(world),
        Carried.Site(clock, ids, here)
      ),
      world.carried,
      BundleWiring.media(transactor(world), world.transaction, sources(world, here), articles(world), bundleSettings),
      world.library,
      BundleWiring.research(transactor(world), world.transaction, Bundle.Chunk(128)),
      IdentityContribution(world.identities, codec)
    )
    def archives(world: World^, here: Id[Origin]): StoredBundles^ =
      val origins = OriginService.InMemory(Some(Origin(here, None, Record.Time.lift.carried(Bundle.Time.now(clock)))))
      StoredBundles(
        Files.inMemory(Location.Bundles),
        BundleWiring.source(
          Composition.dataRegistry,
          bindings(world, here),
          origins,
          Schema.Version("116"),
          Bundle.PageSize(2)
        ),
        bundleSettings,
        Schema.Version("116"),
        codec,
        clock
      )
    def exported(reader: StoredBundles^, scope: Bundle.Scope): Vector[Byte] =
      val bytes = Vector.newBuilder[Byte]
      val output = new Bundle.Output:
        def write(part: Vector[Byte]): Either[Problems, Unit] =
          bytes ++= part
          Right(())
      val _ = accepted(reader.write(scope, output))
      bytes.result()
    def slugOf(name: String): Slug = Slug
      .parsed(Slug.Asked.lift.carried(readFromString[WireSlug](writeToString(Json.fromString(name)))))
      .fold(problem => fail(problem.toString), identity)
    def execute(index: Int, world: World^, here: Id[Origin]): Unit =
      val request = requests(index)
      val body = String(request.input.toArray, UTF_8)
      val expected = response(index)
      if request.path.startsWith("/api/sources/") then
        val row = DataOracle.field(expected, "source")
        moment.set(TestComposition.clock.instant())
        offered.set(
          Vector(UUID.fromString(DataOracle.text(row, "uid"))) ++
            DataOracle.array(expected, "findings").map(row => UUID.fromString(DataOracle.text(row, "uid")))
        )
        val key = Citekey.lift
          .parsed(
            readFromString[WireCitekey](writeToString(Json.fromString(request.path.stripPrefix("/api/sources/"))))
          )
          .fold(problem => fail(problem.toString), identity)
        val _ = accepted(
          sources(world, here)
            .put(key, accepted(WritingControllers.domain(readFromString[WireSourcePut](body))), summon[Creator])
        )
        assertEquals(offered.get(), Vector.empty)
      else
        val slug = slugOf(request.path.stripPrefix("/api/articles/").takeWhile(_ != '/'))
        if request.path.endsWith("/rename") then
          val _ = moment.updateAndGet(_.plusSeconds(1L))
          val to = slugOf(DataOracle.text(DataOracle.json(body), "to"))
          val _ = accepted(writer(world, here).rename(slug = slug, to = to, summon[Creator]))
        else
          val row = DataOracle.field(expected, "article")
          moment.set(Instant.parse(DataOracle.text(row, "updatedAt")))
          if request.method == "PUT" then
            offered.set(Vector(UUID.fromString(DataOracle.text(row, "uid"))))
            val asked = accepted(PutControllers.domain(readFromString[WireArticle.Put](body)))
            val _ = accepted(writer(world, here).put(slug, asked, WritingService.Gate.Lenient, summon[Creator]))
            assertEquals(offered.get(), Vector.empty)
          else if request.method == "PATCH" then
            val asked = accepted(PatchControllers.domain(readFromString[WireArticle.Patch](body)))
            val _ = accepted(writer(world, here).patch(slug, asked, WritingService.Gate.Lenient, summon[Creator]))
            if request.database.endsWith("_xlib_test") then
              val captured = ResearchApplyReplaySuite
                .entries(DataReplay.expected(requests(19)).body, "entities/article-versions.ndjson")
                .filter(version => DataOracle.text(version, "articleUid") == DataOracle.text(row, "uid"))
                .map(version => UUID.fromString(DataOracle.text(version, "uid")).toString)
              assertEquals(
                BundleImportRows.query(
                  settings(world),
                  s"UPDATE article_versions SET uid = '${captured.mkString}'::uuid WHERE slug = '${slug.shown}' RETURNING uid::text"
                ),
                captured
              )
          else fail(s"unsupported research setup request $index")
    val permit = Permit()
    def assessments(world: World^): AssessmentService =
      AssessmentService(transactor(world), PostgresAssessmentRepository(), clock)
    def ledger(world: World^): Map[Id[Record], MergePlanner.LedgerEntry] =
      accepted(MergeHistory(transactor(world), StoredPlans()).snapshot).ledger
    def snapshots(
        world: World^,
        here: Id[Origin],
        earlier: Map[Id[Record], MergePlanner.LedgerEntry]
    ): MergePlanner.Snapshots^ =
      val historyReader = MergeHistory(transactor(world), StoredPlans())
      accepted(
        MergeRule.Set.of(
          Composition.dataRegistry,
          bindings(world, here),
          new MergeRule.Set.Foundation:
            def detached: Either[Problems, MergeRule.Set.Base] =
              for
                state <- world.identities.snapshot(None)
                history <- historyReader.snapshot
              yield MergeRule.Set.Base(
                Bundle.Instance(here, None),
                Map.empty,
                earlier ++ history.ledger,
                state.tombstones.map(_.record).toSet,
                Set.empty,
                history.remembered,
                Vector.empty
              )
        )
      )
    def imported(world: World^, here: Id[Origin], bytes: Vector[Byte]): ImportedBundles.Result =
      val result = accepted(
        ImportWiring
          .database(
            transactor(world),
            world.transaction,
            Composition.dataRegistry,
            snapshots(world, here, ledger(world)),
            archives(world, here),
            sources(world, here),
            assessments(world),
            Files.inMemory(Location.IngestOriginals),
            Body.Length(4096),
            Bytes.Limit(10485760),
            GazetteerService.ToleranceKm(10d),
            Live.fixed(bundleSettings),
            Carried.Site(clock, ids, here),
            permit
          )
          .importFile(
            LibraryApplyReplaySuite.Input(bytes),
            MergePlans.Resolutions(Vector.empty, None),
            decisions,
            Report.Preview.Apply,
            summon[Creator]
          )
      )
      assert(result.mergeId.nonEmpty)
      result
    def pairs(world: World^, statement: String): Vector[(String, String)] =
      BundleImportRows.query(settings(world), statement).map { row =>
        val values = DataOracle.json(row).asArray.getOrElse(fail(row))
        values(0).asString.getOrElse(fail(row)) -> values(1).asString.getOrElse(fail(row))
      }
    def records(world: World^): Vector[(String, String)] = Vector(
      "SELECT json_build_array(uid::text, 'source:' || citekey)::text FROM sources",
      "SELECT json_build_array(origin::text, 'origin-of:' || citekey)::text FROM sources WHERE origin IS NOT NULL",
      "SELECT json_build_array(uid::text, 'article:' || slug)::text FROM articles",
      "SELECT json_build_array(uid::text, 'tombstone:' || kind)::text FROM tombstones",
      "SELECT json_build_array(alias_uid::text, 'alias-of:' || uid::text)::text FROM uid_aliases"
    ).flatMap(pairs(world, _))
    def instance(world: World^, name: String): Vector[(String, String)] =
      pairs(world, "SELECT json_build_array(id::text, 'x')::text FROM instance").map((id, _) => id -> s"instance:$name")
    val steps = DataOracle.steps.filter(_.answer == "research/exchange.txt")
    def tables(world: World^, heading: String, names: Map[String, String]): Vector[String] =
      val start = steps.indexWhere(_.heading == heading)
      val headingStep =
        if heading.startsWith("# home's") || heading.startsWith("# lib's") then
          DataOracle.replay(steps(start))(s"$heading\n").left.toOption.toVector
        else Vector.empty
      headingStep ++ ResearchApplyReplaySuite.tables.zipWithIndex.flatMap { (table, index) =>
        val step = steps(start + 1 + index)
        val expected = DataOracle.block(step, steps.lift(start + 2 + index))
        val found = BundleImportRows
          .query(settings(world), s"""SELECT to_jsonb(x)::text FROM (SELECT ${table._2} FROM "${table._1}") x""")
          .map(row =>
            BundleImportRows.compact(OracleAnswer.sorted(DataOracle.json(LibraryApplyReplaySuite.recorded(row, names))))
          )
          .sorted
        val actual =
          s"## ${table._1} ${found.size} rows\n" + found.mkString("", "\n", if found.isEmpty then "" else "\n")
        val differs = Option.when(actual != expected)(s"$heading ${table._1}\nexpected: $expected\nactual: $actual")
        if step.owner != "S9" then differs.toVector
        else differs.orElse(DataOracle.replay(step)(actual).left.toOption).toVector
      }
    val (first, whole, part, names, mismatches) =
      fixture(Twin.Postgres, fixtureSite, "m8_research_apply_lib") { lib =>
        fixture(Twin.Postgres, fixtureSite, "m8_research_apply_home") { home =>
          val from = origin(lib)
          val into = origin(home)
          val libBundles = archives(lib, from)
          Vector(0, 1, 2, 3, 4, 5, 6, 7).foreach(index => execute(index, lib, from))
          val first = exported(libBundles, Bundle.Scope(None))
          val firstImport = imported(home, into, first)
          val cutoff = Bundle.Time.now(clock)
          execute(11, lib, from)
          execute(12, home, into)
          execute(13, home, into)
          execute(14, lib, from)
          execute(15, lib, from)
          execute(16, home, into)
          execute(17, lib, from)
          execute(18, home, into)
          val whole = exported(libBundles, Bundle.Scope(None))
          val part = exported(libBundles, Bundle.Scope(Some(cutoff)))
          val homeSnapshots = snapshots(home, into, ledger(home))
          val plans = MergePlans(MergePlanner(home.transaction, homeSnapshots), homeSnapshots, libBundles)
          val kept = BundleService(libBundles, permit)
          val uploaded = accepted(kept.upload(LibraryApplyReplaySuite.Input(whole)))
          assertEquals(uploaded.problems, Vector.empty)
          val sessions = Session.Service.InMemory(SharedMemory().cell(Map.empty), clock, permit)
          val controller =
            MergeControllers(kept, plans, sessions, YamlResolution(), Live.fixed(decisions), ServerAnswers())
          def publicPlan(resolution: Option[Merge.Resolution]): Merge.Plan = accepted(
            controller.plan(
              Merge.Plan.Request(WireBundle.Digest.lift.carried(uploaded.sha256), resolution, None, None, None, None)
            )
          )
          val open = accepted(
            plans.planFile(LibraryApplyReplaySuite.Input(whole), MergePlans.Resolutions(Vector.empty, None), decisions)
          )
          val answers = open.issues.issues
            .filter(_.decision.isEmpty)
            .map(value =>
              PlanQuestions
                .Answer(value.issue.id, PlanQuestions.Choice(PlanQuestions.Alternative.KeepRight, None), None)
            )
          val resolution = MergeEncoding(ServerAnswers()).resolution(Resolution(answers, None, None))
          val plansSeen = Vector(publicPlan(None), publicPlan(Some(resolution)))
          val core = accepted(
            plans.planFile(LibraryApplyReplaySuite.Input(whole), MergePlans.Resolutions(answers, None), decisions)
          )
          val appliedSite = Carried.Site(clock, ids, into)
          val application = ImportWiring.applying(
            transactor(home),
            home.transaction,
            Composition.dataRegistry,
            homeSnapshots,
            libBundles,
            sources(home, into),
            assessments(home),
            Files.inMemory(Location.IngestOriginals),
            Body.Length(4096),
            Bytes.Limit(10485760),
            GazetteerService.ToleranceKm(10d),
            Live.fixed(bundleSettings),
            appliedSite,
            permit,
            new MergeApply.Backups:
              def create(creator: Creator)(using Granted.SettingsWrite): Either[Problems, Backup.File] =
                val _ = creator
                Right(Backup.File("histmersion-20260102T030405Z.dump"))
            ,
            StoredApplyJournal(appliedSite),
            MergeWiring.FollowUps(MergeFollowUps(queue(home, into), home.transaction), home.identities, appliedSite)
          )
          val applyJobs = MergeApplyJobs(
            MergeApplyRuns(
              JobService(transactor(home), PostgresJobRepository(), clock, Ids(clock, Random(89))),
              home.transaction
            ),
            application,
            kept,
            controller,
            Live.fixed(decisions),
            Live.fixed(Duration.ofSeconds(30)),
            TestComposition(LibraryOracleServer.bundled, Vector.empty, TestComposition.owner).composition.authorizer,
            Writes.open,
            ServerAnswers(),
            clock,
            JobsControllers.info
          )
          val job = Scope.supervisedWith(applyJobs) {
            given Granted.SettingsRead = Granted.SettingsRead(Principal.Local)
            given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
            val _ = Scope.fork(applyJobs.run())
            accepted(
              applyJobs.start(
                Merge.Apply.Request(
                  WireBundle.Digest.lift.carried(uploaded.sha256),
                  Merge.Hash.lift.carried(core.hash),
                  Some(resolution),
                  None,
                  None,
                  None
                ),
                Creator.Unattributed(Creator.Surface.Rest)
              )
            )
          }
          assertEquals(job.state, Merge.Apply.State.Done, writeToString(job))
          val names = (instance(lib, "lib") ++ instance(home, "home") ++ records(lib) ++ records(home))
            .distinctBy(_._1)
            .toMap ++
            LibraryApplyReplaySuite.issueNames(plansSeen.map(plan => DataOracle.json(writeToString(plan)))) ++
            Map(uploaded.sha256.shown -> "BUNDLE-WHOLE", firstImport.digest.shown -> "BUNDLE-FIRST")
          def compared(heading: String, body: String): Vector[String] =
            val golden = section(heading)
            val recorded = DataOracle.json(LibraryApplyReplaySuite.recorded(body, names))
            val actual = "200 " + OracleAnswer.laidOut(
              OracleAnswer.sorted(
                DomainPlanOracle.optionals(actual = recorded, expected = DataOracle.json(golden.drop(4)))
              )
            )
            val block = s"$heading\n$actual\n"
            Option
              .when(actual != golden)(s"$heading\nexpected:\n$golden\nactual:\n$actual")
              .orElse(
                DataOracle
                  .replaySection(answer = "research/exchange.txt", heading = heading, actual = block)
                  .left
                  .toOption
              )
              .toVector
          val history = HistoryControllers(
            History(transactor(home), PostgresHistoryRepository(), home.historical.names),
            Live.fixed(
              History
                .Settings(listLimit = Bundle.PageSize(100), ledgerLimit = Bundle.PageSize(1000), History.Characters(80))
            ),
            ServerAnswers()
          )
          val applied = job.result.getOrElse(fail("the apply job has no result"))
          val reference =
            readFromString[WireHistory.Reference](writeToString(applied.mergeId.getOrElse(fail("merge id"))))
          val found = compared(heading = "# home merges lib: applied", body = writeToString(job)) ++
            compared(
              heading = "# home merges lib: merges",
              body = writeToString(accepted(history.list(None)))(using WireHistory.Info.listingJson)
            ) ++
            compared(
              heading = "# home merges lib: the merge",
              body = writeToString(accepted(history.show(reference)))
            ) ++
            compared(
              heading = "# home merges lib: the ledger",
              body = writeToString(accepted(history.ledger(WireHistory.Query(uid = None, merge = None, limit = None))))
            ) ++ tables(home, "# home's rows", names) ++ tables(lib, "# lib's rows", names)
          (first, whole, part, names, found)
        }
      }
    val copied = fixture(Twin.Postgres, fixtureSite, "m8_research_apply_copy") { copy =>
      val _ = imported(copy, origin(copy), whole)
      tables(copy, "# the whole bundle imported into an empty collection", names)
    }
    val incremental = fixture(Twin.Postgres, fixtureSite, "m8_research_apply_inc") { inc =>
      val here = origin(inc)
      val _ = imported(inc, here, first)
      val _ = imported(inc, here, part)
      tables(inc, "# the part since imported into inc", names)
    }
    val all = mismatches ++ copied ++ incremental
    assert(all.isEmpty, all.mkString("\n\n"))

object ResearchApplyReplaySuite:
  def entries(bundle: Vector[Byte], entry: String): Vector[Json] =
    val input = GZIPInputStream(ByteArrayInputStream(bundle.toArray))
    try
      @tailrec def entries(found: Vector[Json]): Vector[Json] =
        val header = input.readNBytes(512)
        if header.length < 512 || header.forall(_ == 0.toByte) then found
        else
          val name = String(header.take(100).takeWhile(_ != 0.toByte), UTF_8)
          val size = Integer.parseInt(String(header.slice(124, 136).takeWhile(_ != 0.toByte), UTF_8).trim, 8)
          val content = String(input.readNBytes(size), UTF_8)
          val _ = input.readNBytes((512 - size % 512) % 512)
          entries(
            if name == entry then found ++ content.linesIterator.map(DataOracle.json).toVector
            else found
          )
      entries(Vector.empty)
    finally input.close()

  def tables: Vector[(String, String)] = Vector(
    "articles" -> "slug, title, kind, summary, body, tags, regions, period::text, coverage_reasons, uid",
    "article_versions" -> "slug, summary, body",
    "article_links" -> "*",
    "article_aliases" -> "*",
    "article_critique_reasons" -> "slug, src, dst, reason, set_by",
    "review_ledgers" -> "*",
    "alias_tombstones" -> "*",
    "tombstones" -> "kind, uid",
    "uid_aliases" -> "*",
    "sources" -> "citekey",
    "source_aliases" -> "alias, citekey"
  )

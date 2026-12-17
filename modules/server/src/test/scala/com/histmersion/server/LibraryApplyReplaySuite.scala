package com.histmersion
package server

import api.data.exchange.{Bundle as WireBundle, Merge, MergeHistory as WireHistory}
import api.library.Citekey as WireCitekey
import api.library.sources.{Patch as WirePatch, Put as WirePut, Rename as WireRename}
import domain.automation.worklists.{MergeFollowUps, PostgresQueueRepository, QueueItem, QueueService}
import domain.catalogue.gazetteer.GazetteerService
import domain.kernel.creator.Creator
import domain.kernel.database.Transactor
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.{Citekey, WritingControllers}
import domain.library.acquisition.{AssessmentService, PostgresAssessmentRepository}
import domain.library.sources.{Body, Deletion, PostgresSourceRepository, Samples, Source, SourceService}
import domain.media.assets.Bytes
import domain.research.articles.{ArticleService, PostgresArticleRepository, ResearchReferrer}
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
  Kind,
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
  PlanRelabels,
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
import util.identity.{Ids, Origin, OriginService, PostgresOriginRepository, Record, Tombstone}
import util.jobs.{JobsControllers, JobService, MergeApplyRuns, PostgresJobRepository}
import util.runtime.{Live, Scope}
import util.storage.{Files, Location, Root}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Clock, Duration, Instant, ZoneId, ZoneOffset}
import java.util.{Locale, Random, UUID}
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}

final class LibraryApplyReplaySuite extends FunSuite:
  import CatalogueContributionSuite.{fixture, Twin, World}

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
    val lines = DataOracle.resource("library/exchange.txt").linesIterator.toVector
    val start = lines.lastIndexOf(heading)
    assert(start >= 0, heading)
    lines.drop(start + 1).takeWhile(!_.startsWith("# ")).mkString("\n")

  test("the library apply matches master through owner writes and a persistent job"):
    given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
    given Granted.SettingsRead = Granted.SettingsRead(Principal.Local)
    given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
    given Creator = Creator.Unattributed(Creator.Surface.Rest)
    val requests = DataReplay.requests("LibraryOracleSuite")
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
            .getOrElse(UUID.nameUUIDFromBytes(s"library-apply-${drawn.incrementAndGet()}".getBytes(UTF_8)))
        )
    val fixtureSite = Samples.site.modify(_.clock).setTo(clock).modify(_.ids).setTo(ids)
    fixture(Twin.Postgres, fixtureSite, "m8_library_apply_lib") { lib =>
      fixture(Twin.Postgres, fixtureSite, "m8_library_apply_home") { home =>
        def transactor(world: World^): Transactor = world.postgres.getOrElse(fail("database replay"))
        def settings(world: World^): DatabaseSettings = world.database.getOrElse(fail("database replay"))
        def origin(world: World^): OriginService = OriginService(transactor(world), PostgresOriginRepository())
        val from = accepted(origin(lib).label(expected = None, label = Some(Origin.Label("zxlib")))).id
        val into = accepted(origin(home).here()).id
        val site = fixtureSite.modify(_.origin).setTo(from)
        val homeSite = fixtureSite.modify(_.origin).setTo(into)
        def sources(world: World^, active: SourceService.Site): SourceService = SourceService(
          transactor(world),
          PostgresSourceRepository(),
          active,
          Source.Referrer.Registry(Vector(ResearchReferrer(PostgresArticleRepository(), clock)))
        )
        def articles(world: World^): ArticleService = ArticleService(transactor(world), PostgresArticleRepository())
        def queue(world: World^, at: Id[Origin]): QueueService =
          QueueService(transactor(world), PostgresQueueRepository(), Carried.Site(clock, ids, at))
        def bindings(world: World^, active: SourceService.Site) = Vector(
          BundleWiring.automation(
            transactor(world),
            world.transaction,
            sources(world, active),
            articles(world),
            Carried.Site(clock, ids, from)
          ),
          world.carried,
          BundleWiring.media(
            transactor(world),
            world.transaction,
            sources(world, active),
            articles(world),
            bundleSettings
          ),
          world.library,
          BundleWiring.research(transactor(world), world.transaction, Bundle.Chunk(128)),
          IdentityContribution(world.identities, codec)
        )
        def archives(world: World^, active: SourceService.Site, instance: Bundle.Instance): StoredBundles^ =
          val origins = OriginService.InMemory(
            Some(Origin(instance.id, instance.label, Record.Time.lift.carried(Bundle.Time.now(clock))))
          )
          StoredBundles(
            Files.inMemory(Location.Bundles),
            BundleWiring.source(
              Composition.dataRegistry,
              bindings(world, active),
              origins,
              Schema.Version("116"),
              Bundle.PageSize(2)
            ),
            bundleSettings,
            Schema.Version("116"),
            codec,
            clock
          )
        def exported(reader: StoredBundles^): Vector[Byte] =
          val bytes = Vector.newBuilder[Byte]
          val output = new Bundle.Output:
            def write(part: Vector[Byte]): Either[Problems, Unit] =
              bytes ++= part
              Right(())
          val _ = accepted(reader.write(Bundle.Scope(None), output))
          bytes.result()
        def execute(index: Int, world: World^, active: SourceService.Site, here: Id[Origin]): Unit =
          val source = sources(world, active)
          val request = requests(index)
          val key = Citekey.lift
            .parsed(
              readFromString[WireCitekey]("\"" + request.path.stripPrefix("/api/sources/").takeWhile(_ != '/') + "\"")
            )
            .fold(problem => fail(problem.toString), identity)
          val body = String(request.input.toArray, UTF_8)
          val _ = moment.updateAndGet(_.plusSeconds(1L))
          if request.method == "PUT" then
            val row = DataOracle.field(response(index), "source")
            val existing =
              accepted(source.citekeys).flatMap(key => accepted(source.findings(key))).map(_.uid.shown).toSet
            offered.set(
              Vector(UUID.fromString(DataOracle.text(row, "uid"))) ++
                DataOracle
                  .array(response(index), "findings")
                  .map(row => DataOracle.text(row, "uid"))
                  .filterNot(existing)
                  .map(UUID.fromString)
            )
            val _ = accepted(
              source.put(key, accepted(WritingControllers.domain(readFromString[WirePut](body))), summon[Creator])
            )
            assertEquals(offered.get(), Vector.empty)
          else if request.method == "PATCH" then
            val _ = accepted(
              source.patch(key, accepted(WritingControllers.domain(readFromString[WirePatch](body))), summon[Creator])
            )
          else if request.path.endsWith("/rename") then
            val to = Citekey.lift
              .parsed(readFromString[WireRename](body).newCitekey)
              .fold(problem => fail(problem.toString), identity)
            val _ = accepted(source.rename(citekey = key, to = to, summon[Creator]))
          else if request.path.endsWith("/delete") then
            val before = accepted(source.get(key))
            val done = accepted(source.delete(key, Deletion.Mode.Apply, summon[Creator]))
            accepted(
              world.identities.bury(
                Tombstone(
                  before.uid,
                  Kind.Source.record,
                  before.origin,
                  Record.Time.lift.carried(Source.Time.of(clock))
                )
              )
            )
            offered.set(Vector(UUID.nameUUIDFromBytes("library-deletion-log".getBytes(UTF_8))))
            val _ = accepted(
              queue(world, here).add(
                QueueItem.Add(
                  QueueItem.List.Log,
                  readFromString[QueueItem.Text](
                    writeToString(
                      s"deleted ${before.citekey.shown} (${before.title.shown}): ${done.edgesIn.size} edges in (parked), ${done.aliases.size} aliases"
                    )
                  ),
                  Some(QueueItem.Topic("2026-01-02")),
                  None
                )
              )(using Creator.Manual(Creator.Part.Known(Creator.Surface.Internal)))
            )
            assertEquals(offered.get(), Vector.empty)
          else fail(s"unsupported library setup request $index")
        Vector(1, 2, 3, 4).foreach(index => execute(index, lib, site, from))
        val libBundles = archives(lib, site, Bundle.Instance(from, Some(Origin.Label("zxlib"))))
        val first = exported(libBundles)
        val empty = accepted(
          MergeRule.Set.of(
            Composition.dataRegistry,
            bindings(home, homeSite),
            new MergeRule.Set.Foundation:
              def detached: Either[Problems, MergeRule.Set.Base] = Right(
                MergeRule.Set.Base(
                  Bundle.Instance(into, None),
                  Map.empty,
                  Map.empty,
                  Set.empty,
                  Set.empty,
                  Map.empty,
                  Vector.empty
                )
              )
          )
        )
        val permit = Permit()
        val homeOriginals = Files.inMemory(Location.IngestOriginals)
        val homeSites = Carried.Site(clock, ids, into)
        def assessments(world: World^): AssessmentService =
          AssessmentService(transactor(world), PostgresAssessmentRepository(), clock)
        val initial = accepted(
          ImportWiring
            .database(
              transactor(home),
              home.transaction,
              Composition.dataRegistry,
              empty,
              libBundles,
              sources(home, homeSite),
              assessments(home),
              homeOriginals,
              Body.Length(4096),
              Bytes.Limit(10485760),
              GazetteerService.ToleranceKm(10d),
              Live.fixed(bundleSettings),
              homeSites,
              permit
            )
            .importFile(
              LibraryApplyReplaySuite.Input(first),
              MergePlans.Resolutions(Vector.empty, None),
              decisions,
              Report.Preview.Apply,
              summon[Creator]
            )
        )
        assert(initial.mergeId.nonEmpty)
        val firstLedger = accepted(MergeHistory(transactor(home), StoredPlans()).snapshot).ledger
        Vector(8, 10, 12, 14, 16, 18).zip(Vector(9, 11, 13, 15, 17).map(Some(_)) :+ None).foreach { (atLib, atHome) =>
          execute(atLib, lib, site, from)
          atHome.foreach(index => execute(index, home, homeSite, into))
        }
        val bundle = exported(libBundles)
        val historyReader = MergeHistory(transactor(home), StoredPlans())
        val foundation = new MergeRule.Set.Foundation:
          def detached: Either[Problems, MergeRule.Set.Base] =
            for
              state <- home.identities.snapshot(None)
              history <- historyReader.snapshot
            yield MergeRule.Set.Base(
              Bundle.Instance(into, None),
              Map.empty,
              firstLedger ++ history.ledger,
              state.tombstones.map(_.record).toSet,
              Set.empty,
              history.remembered,
              Vector.empty
            )
        val snapshots = accepted(MergeRule.Set.of(Composition.dataRegistry, bindings(home, homeSite), foundation))
        val plans = MergePlans(MergePlanner(home.transaction, snapshots), snapshots, libBundles)
        val kept = BundleService(libBundles, permit)
        val uploaded = accepted(kept.upload(LibraryApplyReplaySuite.Input(bundle)))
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
          plans.planFile(
            LibraryApplyReplaySuite.Input(bundle),
            MergePlans.Resolutions(Vector.empty, None),
            decisions
          )
        )
        val answers = open.issues.issues
          .filter(_.decision.isEmpty)
          .map(value =>
            val choice = if value.issue.kind == PlanQuestions.Kind.CitekeyCollision then
              PlanQuestions.Choice(PlanQuestions.Alternative.RenameRight, Some(PlanRelabels.Label("zxtaken2020_xlib")))
            else PlanQuestions.Choice(PlanQuestions.Alternative.KeepRight, None)
            PlanQuestions.Answer(value.issue.id, choice, None)
          )
        val resolution = MergeEncoding(ServerAnswers()).resolution(Resolution(answers, None, None))
        val plansSeen = Vector(publicPlan(None), publicPlan(Some(resolution)))
        val core = accepted(
          plans.planFile(LibraryApplyReplaySuite.Input(bundle), MergePlans.Resolutions(answers, None), decisions)
        )
        val appliedSite = Carried.Site(clock, ids, into)
        val application = ImportWiring.applying(
          transactor(home),
          home.transaction,
          Composition.dataRegistry,
          snapshots,
          libBundles,
          sources(home, homeSite),
          assessments(home),
          homeOriginals,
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
        def pairs(world: World^, statement: String): Vector[(String, String)] =
          BundleImportRows.query(settings(world), statement).map { row =>
            val values = DataOracle.json(row).asArray.getOrElse(fail(row))
            values(0).asString.getOrElse(fail(row)) -> values(1).asString.getOrElse(fail(row))
          }
        def records(world: World^): Vector[(String, String)] = Vector(
          "SELECT json_build_array(uid::text, 'source:' || citekey)::text FROM sources",
          "SELECT json_build_array(origin::text, 'origin-of:' || citekey)::text FROM sources WHERE origin IS NOT NULL",
          "SELECT json_build_array(uid::text, 'finding:' || id)::text FROM findings",
          "SELECT json_build_array(uid::text, 'tombstone:' || kind)::text FROM tombstones",
          "SELECT json_build_array(alias_uid::text, 'alias-of:' || uid::text)::text FROM uid_aliases"
        ).flatMap(pairs(world, _))
        def instance(world: World^, name: String): Vector[(String, String)] =
          pairs(world, "SELECT json_build_array(id::text, 'x')::text FROM instance").map((id, _) =>
            id -> s"instance:$name"
          )
        val names = (instance(lib, "lib") ++ instance(home, "home") ++ records(lib) ++ records(home))
          .distinctBy(_._1)
          .toMap ++
          LibraryApplyReplaySuite.issueNames(plansSeen.map(plan => DataOracle.json(writeToString(plan)))) ++
          Map(uploaded.sha256.shown -> "BUNDLE-WHOLE", initial.digest.shown -> "BUNDLE-FIRST")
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
              DataOracle.replaySection(answer = "library/exchange.txt", heading = heading, actual = block).left.toOption
            )
            .toVector
        val appliedSection = compared(heading = "# home merges lib: applied", body = writeToString(job))
        val history = HistoryControllers(
          History(transactor(home), PostgresHistoryRepository(), home.historical.names),
          Live.fixed(
            History
              .Settings(listLimit = Bundle.PageSize(100), ledgerLimit = Bundle.PageSize(1000), History.Characters(80))
          ),
          ServerAnswers()
        )
        val mergesSection = compared(
          heading = "# home merges lib: merges",
          body = writeToString(accepted(history.list(None)))(using WireHistory.Info.listingJson)
        )
        val applied = job.result.getOrElse(fail("the apply job has no result"))
        val reference =
          readFromString[WireHistory.Reference](writeToString(applied.mergeId.getOrElse(fail("merge id"))))
        val mergeSection =
          compared(heading = "# home merges lib: the merge", body = writeToString(accepted(history.show(reference))))
        val ledgerSection = compared(
          heading = "# home merges lib: the ledger",
          body = writeToString(accepted(history.ledger(WireHistory.Query(uid = None, merge = None, limit = None))))
        )
        val steps = DataOracle.steps.filter(_.answer == "library/exchange.txt")
        val start = steps.indexWhere(_.heading == "# home's rows")
        val heading = DataOracle.replay(steps(start))("# home's rows\n").left.toOption.toVector
        val tables = steps.drop(start + 1)
        assertEquals(tables.size, LibraryApplyReplaySuite.tables.size)
        val mismatches = appliedSection ++ mergesSection ++ mergeSection ++ ledgerSection ++ heading ++
          tables.zipWithIndex.flatMap { (step, index) =>
            val (table, columns) = LibraryApplyReplaySuite.tables(index)
            val expected = DataOracle.block(step, tables.lift(index + 1))
            val rows = BundleImportRows
              .query(settings(home), s"""SELECT to_jsonb(x)::text FROM (SELECT $columns FROM "$table") x""")
              .map(row =>
                BundleImportRows.compact(
                  OracleAnswer.sorted(DataOracle.json(LibraryApplyReplaySuite.recorded(row, names)))
                )
              )
              .sorted
            val actual = s"## $table ${rows.size} rows\n" + rows.mkString("", "\n", if rows.isEmpty then "" else "\n")
            Option
              .when(actual != expected)(s"$table\nexpected: $expected\nactual: $actual")
              .orElse(DataOracle.replay(step)(actual).left.toOption)
              .toVector
          }
        assert(mismatches.isEmpty, mismatches.mkString("\n\n"))
      }
    }

object LibraryApplyReplaySuite:
  final private[server] class Input(bytes: Vector[Byte]) extends Bundle.Input:
    private val pending = AtomicReference(bytes)
    def next(): Either[Problems, Option[Vector[Byte]]] =
      val before = pending.get()
      if before.isEmpty then Right(None)
      else
        val part = before.take(4096)
        pending.set(before.drop(part.size))
        Right(Some(part))

  def tables: Vector[(String, String)] = Vector(
    "sources" -> "citekey, title, authors, doi, year, venue, status, topics, regions, tags, summary, notes, period::text, ocr_markdown, sha256, origin",
    "source_aliases" -> "alias, citekey",
    "source_chunks" -> "citekey, ord, heading",
    "source_identifiers" -> "*",
    "findings" -> "id, citekey, claim, region_name, ST_AsText(geom) AS geom, period::text, period_name, tags, confidence",
    "finding_places" -> "*",
    "edges" -> "*",
    "unresolved_edges" -> "*",
    "assessments" -> "*",
    "tombstones" -> "kind, uid",
    "uid_aliases" -> "*",
    "queue_items" -> "list, text, topic, status"
  )

  private def measured: Set[String] =
    Set("bytes", "files", "durationMs", "elapsedMs", "tookMillis", "ageSeconds", "totalBytes")
  private def issueArrays: Set[String] =
    Set("issues", "resolve", "resolutions", "resolutionErrors", "problems", "decisions", "remembered")

  def recorded(body: String, names: Map[String, String]): String =
    def fields(value: Json): Json = value match
      case Json.Obj(objectValue) =>
        Json.Obj(JsonObject(objectValue.fields.map { (name, value) =>
          val digest = name.toLowerCase(Locale.ROOT).matches(".*(rev|hash|sha256)(_?(after|before))?")
          name -> (
            if measured(name) && value.asNumber.nonEmpty then Json.fromString("N")
            else if digest && value.asString.nonEmpty then Json.fromString("DIGEST")
            else fields(value)
          )
        }))
      case Json.Arr(values) => Json.fromValues(values.map(fields))
      case other            => other
    def issues(value: Json): Json = value match
      case Json.Obj(objectValue) =>
        Json.Obj(JsonObject(objectValue.fields.map { (name, value) =>
          val inner = issues(value)
          name -> (inner match
            case Json.Arr(values) if issueArrays(name) =>
              Json.fromValues(values.sortBy(element => OracleAnswer.laidOut(OracleAnswer.sorted(element))))
            case other => other)
        }))
      case Json.Arr(values) => Json.fromValues(values.map(issues))
      case other            => other
    val normal = OracleAnswer(names).of(200, writeToString(fields(DataOracle.json(body)))).drop(4)
    val stamped = "(?<![-\\w])[0-9a-f]{8}(?![-\\w])".r.replaceAllIn(
      "plan [0-9a-f]{8}\\b".r.replaceAllIn("\\d{8}T\\d{6}Z(?:-\\d+)?".r.replaceAllIn(normal, "STAMP"), "plan PLAN"),
      "SHORT"
    )
    writeToString(issues(DataOracle.json(stamped)))

  def issueNames(plans: Vector[Json]): Map[String, String] =
    val issues = plans
      .flatMap(plan => DataOracle.array(plan, "issues"))
      .map { issue =>
        def label(side: String): Option[String] =
          issue.asObject.flatMap(_(side)).flatMap(_.asObject).flatMap(_("label")).flatMap(_.asString)
        val id = DataOracle.text(issue, "id")
        val kind = issue.asObject.flatMap(_("kind")).flatMap(_.asString).getOrElse("?")
        val title = issue.asObject.flatMap(_("title")).flatMap(_.asString)
        (id, s"${id.take(1)}-issue:$kind:${label("right").orElse(label("left")).getOrElse("?")}", title)
      }
      .distinctBy(_._1)
    issues
      .groupBy(_._2)
      .toVector
      .flatMap((name, same) =>
        if same.size == 1 then same.map(issue => issue._1 -> name)
        else same.sortBy(_._3).zipWithIndex.map((issue, index) => issue._1 -> s"$name#${index + 1}")
      )
      .toMap

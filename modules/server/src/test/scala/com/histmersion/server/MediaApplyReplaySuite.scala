package com.histmersion
package server

import api.catalogue.events.Event as WireEvent
import api.catalogue.gazetteer.{Gazetteer as WireGazetteer, GazetteerOperations}
import api.catalogue.periods.PeriodsOperations
import api.data.exchange.{Bundle as WireBundle, Merge, MergeHistory as WireHistory}
import api.library.Citekey as WireCitekey
import api.library.sources.Put as WireSourcePut
import api.media.assets.Asset as WireAsset
import domain.automation.worklists.{MergeFollowUps, PostgresQueueRepository, QueueService}
import domain.catalogue.events.{EventsControllers, GeometryCodec}
import domain.catalogue.gazetteer.{CatalogueJobs, GazetteerControllers, GazetteerService}
import domain.catalogue.periods.PeriodsSources
import domain.kernel.creator.Creator
import domain.kernel.database.Transactor
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.{Citekey, LibraryControllers, WritingControllers}
import domain.library.acquisition.{AssessmentService, PostgresAssessmentRepository}
import domain.library.sources.{
  Body,
  PostgresFigureSources,
  PostgresSourceFacts,
  PostgresSourceRepository,
  Samples,
  Source,
  SourceService
}
import domain.media.assets.{
  Asset,
  AssetRepo,
  AssetService,
  Bytes,
  FigureControllers,
  FigureHeader,
  MediaRepo,
  Mime,
  Name,
  NewFigure,
  ReadService
}
import domain.media.figures.{FigureService, FigureStore}
import domain.media.links.{AssetLink, AssetLinkRepo, AssetLinkService, LinkAliases}
import domain.research.articles.{ArticleService, PostgresArticleRepository, ResearchReferrer}
import kernel.Newtype
import kernel.boundary.json.Base64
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
import util.database.{DatabaseSettings, Schema, SharedMemory, SharedState, SharedTransactor, Writes}
import util.identity.{Ids, Origin, OriginService, PostgresOriginRepository, Record, Tombstone}
import util.jobs.{JobsControllers, JobService, MergeApplyRuns, PostgresJobRepository}
import util.runtime.{Live, Scope}
import util.storage.{Files, Location, Root}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Clock, Duration, Instant, ZoneId, ZoneOffset}
import java.util.{Locale, Random, UUID}
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}

import scala.io.Source as Resource
import scala.util.Try
import scala.util.matching.Regex

final class MediaApplyReplaySuite extends FunSuite:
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

  private def resource(name: String): String =
    val source = Resource.fromResource(name)
    try source.mkString
    finally source.close()

  private def section(heading: String): String =
    val lines = DataOracle.resource("media/exchange.txt").linesIterator.toVector
    val start = lines.lastIndexOf(heading)
    assert(start >= 0, heading)
    lines.drop(start + 1).takeWhile(!_.startsWith("# ")).mkString("\n")

  test("the media apply matches master through owner writes, a real import and a persistent job"):
    given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
    given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
    given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
    given Granted.SettingsRead = Granted.SettingsRead(Principal.Local)
    given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
    given Creator = Creator.Unattributed(Creator.Surface.Rest)
    val requests = DataReplay.requests("MediaOracleSuite")
    def response(index: Int): Json = DataOracle.json(String(DataReplay.expected(requests(index)).body.toArray, UTF_8))
    def input(index: Int): String = String(requests(index).input.toArray, UTF_8)
    def shared(entry: String): Vector[Json] =
      ResearchApplyReplaySuite.entries(DataReplay.expected(requests(34)).body, entry)
    def later(entry: String): Vector[Json] =
      ResearchApplyReplaySuite.entries(DataReplay.expected(requests(45)).body, entry)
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
            .getOrElse(UUID.nameUUIDFromBytes(s"media-apply-${drawn.incrementAndGet()}".getBytes(UTF_8)))
        )
    def offer(rows: Vector[Json]): Unit = offered.set(rows.map(row => UUID.fromString(DataOracle.text(row, "uid"))))
    val fixtureSite = Samples.site.modify(_.clock).setTo(clock).modify(_.ids).setTo(ids)
    def transactor(world: World^): Transactor & SharedTransactor = world.postgres.getOrElse(fail("database replay"))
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
    def facts: PostgresSourceFacts = PostgresSourceFacts(PostgresSourceRepository())
    def assets(world: World^, here: Id[Origin]): AssetService =
      AssetService(transactor(world), AssetRepo(), facts, AssetService.Site(clock, ids, here))
    def links(world: World^, here: Id[Origin]): AssetLinkService = AssetLinkService(
      transactor(world),
      AssetLinkRepo(),
      facts,
      LinkAliases.Known[Unit](Map.empty, Map.empty),
      AssetService.Site(clock, ids, here)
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
    def exported(reader: StoredBundles^): Vector[Byte] =
      val bytes = Vector.newBuilder[Byte]
      val output = new Bundle.Output:
        def write(part: Vector[Byte]): Either[Problems, Unit] =
          bytes ++= part
          Right(())
      val _ = accepted(reader.write(Bundle.Scope(None), output))
      bytes.result()
    val key = Asset.Source("zqfig2001_tell")
    val citekey = Citekey.lift.parsed(key).fold(problem => fail(problem.toString), identity)
    def tick(): Unit =
      val _ = moment.updateAndGet(_.plusSeconds(1L))
    def source(index: Int, world: World^, here: Id[Origin]): Unit =
      tick()
      val row = DataOracle.field(response(index), "source")
      offered.set(
        (Vector(DataOracle.text(row, "uid")) ++ DataOracle
          .array(response(index), "findings")
          .map(DataOracle.text(_, "uid"))).map(UUID.fromString)
      )
      val written = readFromString[WireCitekey](writeToString(DataOracle.field(row, "citekey")))
      val _ = accepted(
        sources(world, here).put(
          Citekey.lift.parsed(written).fold(problem => fail(problem.toString), identity),
          accepted(WritingControllers.domain(readFromString[WireSourcePut](input(index)))),
          summon[Creator]
        )
      )
      assertEquals(offered.get(), Vector.empty)
    def upload(index: Int, world: World^, here: Id[Origin], known: Vector[Json]): Unit =
      tick()
      val inputs = DataOracle
        .json(input(index))
        .asArray
        .getOrElse(fail("no figures"))
        .map(value => readFromString[WireAsset.Input](writeToString(value)))
      val added = NewFigure.dedupe(inputs.map { value =>
        val name = Name.lift.carried(value.name)
        val bytes = Bytes.from(
          accepted(
            Base64.decoded(Base64.lift.carried(value.base64)).left.map(problem => fail(problem.toString))
          ).toVector
        )
        val measured = FigureHeader.file(name, bytes)
        NewFigure(
          name,
          Mime.lift.carried(value.mime),
          bytes,
          value.width.map(NewFigure.Width.lift.carried(_)).orElse(measured.width),
          value.height.map(NewFigure.Height.lift.carried(_)).orElse(measured.height)
        )
      })
      offered.set(added.map { value =>
        known
          .filter(row => DataOracle.text(row, "name") == value.name.shown)
          .map(row => UUID.fromString(DataOracle.text(row, "uid")))
          .headOption
          .getOrElse(UUID.nameUUIDFromBytes(s"media-apply-$index-${value.name.shown}".getBytes(UTF_8)))
      })
      val _ = accepted(assets(world, here).addFigures(key, added, summon[Creator]))
      assertEquals(offered.get(), Vector.empty)
    def patch(index: Int, world: World^, here: Id[Origin]): Unit =
      tick()
      val name =
        Name.lift.carried(readFromString[WireAsset.Name](writeToString(requests(index).path.split('/').last)))
      val saved = accepted(assets(world, here).detail(key, name))
      val asked = DataOracle.json(input(index))
      val body: Json = Json.Obj(
        JsonObject(
          asked.asObject.getOrElse(fail("no patch")).fields :+ ("revision" -> DataOracle.json(
            writeToString(saved.revision)
          ))
        )
      )
      val _ = accepted(
        FigureControllers(
          ReadService(transactor(world), MediaRepo(), facts),
          assets(world, here),
          LibraryControllers.wire
        )
          .patch(
            WireAsset.Source.lift.carried(key),
            WireAsset.Name.lift.carried(name),
            readFromString[WireAsset.Patch](writeToString(body))
          )
      )
    def link(index: Int, world: World^, here: Id[Origin], known: Vector[Json]): Unit =
      tick()
      val value = DataOracle.json(input(index))
      def same(row: Json, field: String): Boolean = DataOracle.text(row, field) == DataOracle.text(value, field)
      offered.set(
        known
          .filter(row =>
            row.asObject.flatMap(_("relation")).isEmpty ||
              (same(row, "relation") && same(row, "targetType") && same(row, "targetId"))
          )
          .map(row => UUID.fromString(DataOracle.text(row, "uid")))
          .take(1)
      )
      val row = AssetLink.Input(
        key,
        readFromString[Name](writeToString(DataOracle.field(value, "assetName"))),
        AssetLink.Relation
          .from(readFromString[AssetLink.Relation.Word](writeToString(DataOracle.field(value, "relation"))))
          .getOrElse(fail("relation")),
        AssetLink.Target(
          AssetLink.Kind
            .from(readFromString[AssetLink.Kind.Word](writeToString(DataOracle.field(value, "targetType"))))
            .getOrElse(fail("target")),
          readFromString[AssetLink.Key](writeToString(DataOracle.field(value, "targetId")))
        ),
        value.asObject.flatMap(_("xywh")).map(value => readFromString[AssetLink.Region](writeToString(value))),
        value.asObject.flatMap(_("notes")).map(value => readFromString[AssetLink.Notes](writeToString(value)))
      )
      val _ = accepted(links(world, here).create(row, summon[Creator]))
    def unlink(world: World^, here: Id[Origin], number: Option[AssetLink.Number], uid: Option[String]): Unit =
      tick()
      val deleted = accepted(links(world, here).list(AssetLink.Query(None, None, None, None)))
        .filter(row =>
          number.forall(_ == row.number) && uid.forall(_ == Id.lift[Record].carried(row.prepared.uid).shown)
        )
      assertEquals(deleted.size, 1)
      deleted.foreach { row =>
        val _ = accepted(links(world, here).delete(row.number, summon[Creator]))
        accepted(
          world.identities.bury(
            Tombstone(
              Id.lift[Record].carried(row.prepared.uid),
              Kind.AssetLink.record,
              here,
              Record.Time.lift.carried(Asset.Time.of(clock))
            )
          )
        )
      }
    def number(index: Int): AssetLink.Number =
      readFromString[AssetLink.Number](writeToString(DataOracle.field(response(index), "id")))
    val seed = MediaApplyReplaySuite.Text.of(resource("periods/periodo-seed.json"))
    def craft(world: World^, here: Id[Origin]): Unit =
      val jobs = JobService.InMemory(SharedState(Map.empty), clock, ids)
      val periodSources = PeriodsSources(
        () => Right(PeriodsOperations.DatasetBody.lift.carried(seed)),
        _ => fail("unexpected PeriodO download"),
        Vector.empty
      )
      val runner = CatalogueJobs(
        jobs,
        world.gazetteer,
        TestComposition.gazetteerFiles,
        world.periods,
        periodSources,
        TestComposition.periodsBounds,
        clock,
        TestComposition.gazetteerSettings
      )
      val gazetteer =
        GazetteerControllers(
          world.gazetteer,
          TestComposition.gazetteerFiles,
          jobs,
          runner,
          TestComposition.gazetteerLimits
        )
      offer(shared("entities/places.ndjson"))
      val _ = accepted(
        gazetteer.imported(
          Some(WireGazetteer.Kind("site")),
          None,
          None,
          GazetteerOperations.Document.lift.carried(MediaApplyReplaySuite.Text.of(input(0)))
        )
      )
      source(1, world, here)
      source(2, world, here)
      val _ = accepted(sources(world, here).licensed(citekey, Source.Licence("CC-BY-4.0")))
      offer(shared("entities/events.ndjson"))
      val writers = world.rebinding.at(at(here))
      val _ = accepted(
        EventsControllers(writers.events, world.scope, TestComposition.eventsLimits, GeometryCodec()).put(
          WireEvent.Id.lift.carried(MediaApplyReplaySuite.Text.of("zq_siege")) -> readFromString[WireEvent.Put](
            input(3)
          )
        )
      )
      upload(4, world, here, shared("entities/assets.ndjson"))
      upload(5, world, here, shared("entities/assets.ndjson"))
      patch(8, world, here)
      patch(9, world, here)
      patch(10, world, here)
      Vector(13, 14, 15, 16, 17).foreach(index => link(index, world, here, shared("entities/asset-links.ndjson")))
      val retired = shared("entities/tombstones.ndjson").map(row => DataOracle.text(row, "uid"))
      link(20, world, here, shared("entities/tombstones.ndjson"))
      assertEquals(offered.get(), Vector.empty)
      retired.foreach(uid => unlink(world, here, None, Some(uid)))
      val _ = accepted(
        FigureStore(transactor(world), PostgresFigureSources(), clock)
          .fillLicences(FigureService.Mode.Preview, summon[Creator])
      )
      val _ = accepted(
        FigureStore(transactor(world), PostgresFigureSources(), clock)
          .fillLicences(FigureService.Mode.Apply, summon[Creator])
      )
    val permit = Permit()
    def assessments(world: World^): AssessmentService =
      AssessmentService(transactor(world), PostgresAssessmentRepository(), clock)
    def snapshots(world: World^, here: Id[Origin]): MergePlanner.Snapshots^ =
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
                history.ledger,
                state.tombstones.map(_.record).toSet,
                Set.empty,
                history.remembered,
                Vector.empty
              )
        )
      )
    def imported(world: World^, here: Id[Origin], bytes: Vector[Byte]): ImportedBundles.Result =
      tick()
      accepted(
        ImportWiring
          .database(
            transactor(world),
            world.transaction,
            Composition.dataRegistry,
            snapshots(world, here),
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
    def pairs(world: World^, statement: String): Vector[(String, String)] =
      BundleImportRows.query(settings(world), statement).map { row =>
        val values = DataOracle.json(row).asArray.getOrElse(fail(row))
        values(0).asString.getOrElse(fail(row)) -> values(1).asString.getOrElse(fail(row))
      }
    def records(world: World^): Vector[(String, String)] = Vector(
      "SELECT json_build_array(uid::text, 'source:' || citekey)::text FROM sources",
      "SELECT json_build_array(uid::text, 'finding:' || id)::text FROM findings",
      "SELECT json_build_array(uid::text, 'event:' || id)::text FROM events",
      "SELECT json_build_array(uid::text, 'place:' || id)::text FROM places",
      "SELECT json_build_array(uid::text, 'asset:' || coalesce(citekey || '/' || name, provider || ':' || provider_key))::text FROM assets",
      "SELECT json_build_array(uid::text, 'asset-link:' || citekey || '/' || asset_name || ':' || relation || ':' || target_type || ':' || target_id)::text FROM asset_links",
      "SELECT json_build_array(uid::text, 'tombstone:' || kind)::text FROM tombstones",
      "SELECT json_build_array(alias_uid::text, 'alias-of:' || uid::text)::text FROM uid_aliases"
    ).flatMap(pairs(world, _))
    def instance(world: World^, name: String): Vector[(String, String)] =
      pairs(world, "SELECT json_build_array(id::text, 'x')::text FROM instance").map((id, _) => id -> s"instance:$name")
    val steps = DataOracle.steps.filter(_.answer == "media/exchange.txt")
    val mismatches =
      fixture(Twin.Postgres, fixtureSite, "m8_media_apply_src") { src =>
        fixture(Twin.Postgres, fixtureSite, "m8_media_apply_home") { home =>
          val from = origin(src)
          val into = origin(home)
          craft(src, from)
          val srcBundles = archives(src, from)
          val _ = imported(home, into, exported(srcBundles))
          patch(37, src, from)
          patch(38, home, into)
          upload(39, src, from, later("entities/assets.ndjson"))
          upload(40, home, into, Vector.empty)
          upload(41, src, from, later("entities/assets.ndjson"))
          link(42, src, from, later("entities/asset-links.ndjson"))
          link(43, home, into, Vector.empty)
          unlink(src, from, Some(number(44)), None)
          val whole = exported(srcBundles)
          val homeSnapshots = snapshots(home, into)
          val plans = MergePlans(MergePlanner(home.transaction, homeSnapshots), homeSnapshots, srcBundles)
          val kept = BundleService(srcBundles, permit)
          val uploaded = accepted(kept.upload(LibraryApplyReplaySuite.Input(whole)))
          assertEquals(uploaded.problems, Vector.empty)
          val controller = MergeControllers(
            kept,
            plans,
            Session.Service.InMemory(SharedMemory().cell(Map.empty), clock, permit),
            YamlResolution(),
            Live.fixed(decisions),
            ServerAnswers()
          )
          val first = accepted(
            plans.planFile(LibraryApplyReplaySuite.Input(whole), MergePlans.Resolutions(Vector.empty, None), decisions)
          )
          val answers = first.issues.issues.map(value =>
            PlanQuestions.Answer(value.issue.id, PlanQuestions.Choice(PlanQuestions.Alternative.KeepRight, None), None)
          )
          val resolution = MergeEncoding(ServerAnswers()).resolution(Resolution(answers, None, None))
          val core = accepted(
            plans.planFile(LibraryApplyReplaySuite.Input(whole), MergePlans.Resolutions(answers, None), decisions)
          )
          tick()
          val appliedSite = Carried.Site(clock, ids, into)
          val application = ImportWiring.applying(
            transactor(home),
            home.transaction,
            Composition.dataRegistry,
            homeSnapshots,
            srcBundles,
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
          val names = (records(src) ++ records(home) ++ instance(src, "xsrc") ++ instance(home, "xhome"))
            .distinctBy(_._1)
            .toMap
          def compared(heading: String, body: String): Vector[String] =
            val golden = section(heading)
            val actual = "200 " + MediaApplyReplaySuite.recorded(body = body, names, golden = golden.drop(4))
            val block = s"$heading\n$actual\n"
            Option
              .when(actual != golden)(s"$heading\nexpected:\n$golden\nactual:\n$actual")
              .orElse(
                DataOracle.replaySection(answer = "media/exchange.txt", heading = heading, actual = block).left.toOption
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
          val start = steps.indexWhere(_.heading == "# home's rows")
          val headingStep = DataOracle.replay(steps(start))("# home's rows\n").left.toOption.toVector
          val initial = steps.indexWhere(_.heading == "# its rows")
          assertEquals(DataOracle.digest("# its rows\n"), steps(initial).sha256)
          val tables = MediaApplyReplaySuite.tables.zipWithIndex.flatMap { (table, index) =>
            val step = steps(start + 1 + index)
            val expected = DataOracle.block(step, steps.lift(start + 2 + index))
            val found = BundleImportRows
              .query(settings(home), table._2)
              .map(row => MediaApplyReplaySuite.row(row, names))
              .sorted
            val actual =
              s"## ${table._1} ${found.size} rows\n" + found.mkString("", "\n", if found.isEmpty then "" else "\n")
            val repeated = steps(initial + 1 + index)
            assertEquals(DataOracle.digest(actual), repeated.sha256, repeated.id)
            Option
              .when(actual != expected)(s"${table._1}\nexpected: $expected\nactual: $actual")
              .orElse(DataOracle.replay(step)(actual).left.toOption)
              .toVector
          }
          compared(heading = "# applied", body = writeToString(job)) ++
            compared(
              heading = "# the ledger",
              body = writeToString(accepted(history.ledger(WireHistory.Query(uid = None, merge = None, limit = None))))
            ) ++ headingStep ++ tables
        }
      }
    assert(mismatches.isEmpty, mismatches.mkString("\n\n"))

object MediaApplyReplaySuite:
  object Text extends Newtype[String, Pure]:
    def of(value: String): Text.T = carry(value)

  def tables: Vector[(String, String)] = Vector(
    "assets" -> """SELECT (to_jsonb(x) - 'bytes' - 'thumb' || jsonb_build_object('bytes', length(x.bytes), 'thumb',
                length(x.thumb), 'thumbSha', encode(sha256(coalesce(x.thumb, ''::bytea)), 'hex'),
                'geom', ST_AsText(x.geom)))::text FROM assets x""",
    "asset_links" -> """SELECT to_jsonb(x)::text FROM "asset_links" x""",
    "media_links" -> """SELECT to_jsonb(x)::text FROM "media_links" x""",
    "media_checks" -> """SELECT to_jsonb(x)::text FROM "media_checks" x"""
  )

  private def uuid: Regex =
    "\\b[A-Z]-[0-9a-f]{8}\\b|[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}".r
  private def time: Regex = "\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}:\\d{2}(?:\\.\\d+)?(?:Z|[+-]\\d{2}(?::?\\d{2})?)?".r
  private def added: Regex = "(\"added(?:Date|_date)\" ?: ?)\"\\d{4}-\\d{2}-\\d{2}\"".r
  private def planned: Regex = "plan [0-9a-f]{8}\\b".r
  private def duration: Regex = "(\"(?:durationMs|elapsedMs|tookMillis|ageSeconds)\" ?: ?)\\d+".r
  private def stamp: Regex = "\\d{8}T\\d{6}Z(?:-\\d+)?".r
  private def short: Regex = "(?<![-\\w])[0-9a-f]{8}(?![-\\w])".r
  private def labelled: Regex = "-[0-9a-f]{8}(?=(?:-\\d+)?\\.(?:png|jpg)\\b)".r
  private def hashOrdered: Set[String] = Set("issues", "resolve", "remembered")

  private def digested(value: Json): Json = value match
    case Json.Obj(fields) =>
      Json.Obj(JsonObject(fields.fields.map { (name, inner) =>
        val digest = name == "bundle" || name.toLowerCase(Locale.ROOT).matches(".*(rev|hash)(_?(after|before))?")
        name -> (if digest && inner.asString.nonEmpty then Json.fromString("DIGEST") else digested(inner))
      }))
    case Json.Arr(values) => Json.fromValues(values.map(digested))
    case other            => other

  private def resorted(value: Json): Json = value match
    case Json.Obj(fields) =>
      Json.Obj(JsonObject(fields.fields.map { (name, inner) =>
        val walked = resorted(inner)
        name -> (walked match
          case Json.Arr(values) if hashOrdered(name) =>
            Json.fromValues(values.sortBy(element => OracleAnswer.laidOut(OracleAnswer.sorted(element))))
          case other => other)
      }))
    case Json.Arr(values) => Json.fromValues(values.map(resorted))
    case other            => other

  private def normalised(text: String, names: Map[String, String]): String =
    def named(found: Regex.Match, otherwise: String): String =
      Regex.quoteReplacement(Option(found.matched).flatMap(names.get).getOrElse(otherwise))
    val identified = uuid.replaceAllIn(text, found => named(found, "UUID"))
    val timed = duration.replaceAllIn(added.replaceAllIn(time.replaceAllIn(identified, "TS"), "$1\"DAY\""), "$1N")
    val stamped = labelled.replaceAllIn(
      stamp.replaceAllIn(planned.replaceAllIn(timed, "plan PLAN"), "STAMP"),
      "-LABEL"
    )
    short.replaceAllIn(stamped, found => named(found, "SHORT"))

  private def parsed(text: String): Option[Json] = Try(DataOracle.json(text)).toOption

  def recorded(body: String, names: Map[String, String], golden: String): String =
    val expected =
      parsed(golden.replaceAll("(?m)(\" : )N(,?)$", "$1\"N\"$2")).getOrElse(throw IllegalArgumentException(golden))
    val actual = digested(DataOracle.json(body))
    val text = normalised(
      OracleAnswer.laidOut(
        OracleAnswer.sorted(Try(DomainPlanOracle.optionals(actual = actual, expected = expected)).getOrElse(actual))
      ),
      names
    )
    parsed(text).fold(text)(json => OracleAnswer.laidOut(OracleAnswer.sorted(resorted(json))))

  def row(value: String, names: Map[String, String]): String =
    val text = normalised(BundleImportRows.compact(OracleAnswer.sorted(digested(DataOracle.json(value)))), names)
    parsed(text).fold(text)(json => BundleImportRows.compact(OracleAnswer.sorted(resorted(json))))

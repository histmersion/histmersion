package com.histmersion
package server

import api.catalogue.events.Event as WireEvent
import api.catalogue.gazetteer.{Gazetteer as WireGazetteer, GazetteerOperations}
import api.catalogue.periods.PeriodsOperations
import api.data.exchange.{Bundle as WireBundle, Merge}
import api.library.Citekey as WireCitekey
import api.library.sources.Put as WireSourcePut
import api.media.assets.Asset as WireAsset
import domain.automation.worklists.{MergeFollowUps, PostgresQueueRepository, QueueService}
import domain.catalogue.events.{Event, EventsControllers, GeometryCodec}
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
import operations.grant.{Authorizer, Grant}
import server.data.IdentityContribution
import util.data.backup.Backup
import util.data.exchange.{
  Bundle,
  BundleEncoding,
  BundleService,
  Carried,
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
import java.util.{Random, UUID}
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}

import scala.io.Source as Resource

final class MediaMergeApplySuite extends FunSuite:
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

  test("a diverged media merge keeps both sides' figures, renames a colliding one with its links, drops deleted links"):
    given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
    given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
    given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
    given Granted.SettingsRead = Granted.SettingsRead(Principal.Local)
    given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
    given Creator = Creator.Unattributed(Creator.Surface.Rest)
    val requests = DataReplay.requests("MediaOracleSuite")
    def response(index: Int): Json = DataOracle.json(ByteFixture.text(DataReplay.expected(requests(index)).body))
    def input(index: Int): String = ByteFixture.text(requests(index).input)
    def shared(entry: String): Vector[Json] =
      DataReplay.entries(DataReplay.expected(requests(34)).body, entry)
    def later(entry: String): Vector[Json] =
      DataReplay.entries(DataReplay.expected(requests(45)).body, entry)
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
      BundleWiring.personal(transactor(world), world.transaction),
      IdentityContribution(world.identities, codec)
    )
    def archives(world: World^, here: Id[Origin]): StoredBundles^ =
      val origins = OriginService.InMemory(Some(Origin(here, None, Record.Time.lift.carried(Bundle.Time.now(clock)))))
      StoredBundles(
        Files.inMemory(Location.Bundles),
        BundleWiring.source(
          DataComposition.dataRegistry,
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
        def write(part: Bundle.Part): Either[Problems, Unit] =
          bytes ++= Bundle.Part.vector(part)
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
    val seed = MediaMergeApplySuite.Text.of(resource("periods/periodo-seed.json"))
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
        TestDataDefaults.gazetteerFiles,
        world.periods,
        periodSources,
        TestDataDefaults.periodsBounds,
        clock,
        TestDataDefaults.gazetteerSettings
      )
      val gazetteer =
        GazetteerControllers(
          world.gazetteer,
          TestDataDefaults.gazetteerFiles,
          jobs,
          runner,
          TestDataDefaults.gazetteerLimits
        )
      offer(shared("entities/places.ndjson"))
      val _ = accepted(
        gazetteer.imported(
          Some(WireGazetteer.Kind("site")),
          None,
          None,
          GazetteerOperations.Document.lift.carried(MediaMergeApplySuite.Text.of(input(0)))
        )
      )
      source(1, world, here)
      source(2, world, here)
      val _ = accepted(sources(world, here).licensed(citekey, Source.Licence("CC-BY-4.0")))
      offer(shared("entities/events.ndjson"))
      val writers = world.rebinding.at(at(here))
      val _ = accepted(
        EventsControllers(
          writers.events,
          world.scope,
          TestDataDefaults.eventsLimits,
          GeometryCodec(),
          TestDataDefaults.catalogueStanding,
          Event.ArticleRef.Citing.none
        ).put(
          WireEvent.Id.lift.carried(MediaMergeApplySuite.Text.of("zq_siege")) -> readFromString[WireEvent.Put](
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
          DataComposition.dataRegistry,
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
            DataComposition.dataRegistry,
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
            LibraryMergeApplySuite.Input(bytes),
            MergePlans.Resolutions(Vector.empty, None),
            decisions,
            Report.Preview.Apply,
            summon[Creator]
          )
      )
    def rows(world: World^, statement: String): Vector[Vector[String]] =
      BundleImportRows.query(settings(world), statement).map { row =>
        DataOracle.json(row).asArray.getOrElse(fail(row)).map(_.asString.getOrElse(fail(row))).toVector
      }
    def figures(world: World^): Map[String, MediaMergeApplySuite.Figure] = rows(
      world,
      "SELECT json_build_array(uid::text, coalesce(name, ''), encode(sha256(bytes), 'hex'), " +
        "coalesce(caption, ''))::text FROM assets"
    ).map(row => row(0) -> MediaMergeApplySuite.Figure(name = row(1), sha = row(2), caption = row(3))).toMap
    def linked(world: World^): Map[String, MediaMergeApplySuite.Link] = rows(
      world,
      "SELECT json_build_array(uid::text, asset_name, relation, target_type, target_id)::text FROM asset_links"
    ).map(row => row(0) -> MediaMergeApplySuite.Link(figure = row(1), target = s"${row(2)}:${row(3)}:${row(4)}")).toMap
    def buried(world: World^): Set[String] =
      rows(world, "SELECT json_build_array(uid::text)::text FROM tombstones").map(_(0)).toSet
    def counted(world: World^, table: String): Int =
      rows(world, s"SELECT json_build_array(count(*)::text)::text FROM $table").headOption
        .flatMap(_.headOption)
        .flatMap(_.toIntOption)
        .getOrElse(fail(table))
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
        val sent = figures(src)
        val held = figures(home)
        val sentLinks = linked(src)
        val heldLinks = linked(home)
        val deleted = heldLinks.keySet.intersect(buried(src))
        assert(deleted.nonEmpty, "src deleted a link home holds")
        val homeSnapshots = snapshots(home, into)
        val plans = MergePlans(MergePlanner(home.transaction, homeSnapshots), homeSnapshots, srcBundles)
        val kept = BundleService(srcBundles, permit)
        val uploaded = accepted(kept.upload(LibraryMergeApplySuite.Input(whole)))
        assertEquals(uploaded.problems, Vector.empty)
        val controller = MergeControllers(
          kept,
          plans,
          Session.Service.InMemory(SharedMemory().cell(Map.empty), clock, permit),
          YamlResolution(),
          Live.fixed(decisions),
          ResearchAnswers()
        )
        val first = accepted(
          plans.planFile(LibraryMergeApplySuite.Input(whole), MergePlans.Resolutions(Vector.empty, None), decisions)
        )
        val answers = first.issues.issues.map(value =>
          PlanQuestions.Answer(value.issue.id, PlanQuestions.Choice(PlanQuestions.Alternative.KeepRight, None), None)
        )
        val resolution = MergeEncoding(ResearchAnswers()).resolution(Resolution(answers, None, None))
        val core = accepted(
          plans.planFile(LibraryMergeApplySuite.Input(whole), MergePlans.Resolutions(answers, None), decisions)
        )
        tick()
        val appliedSite = Carried.Site(clock, ids, into)
        val application = ImportWiring.applying(
          transactor(home),
          home.transaction,
          DataComposition.dataRegistry,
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
          Authorizer(new Authorizer.Policy:
            def permits(principal: Principal): Set[Grant.Name] = Grant.all.map(_.name).toSet),
          Writes.open,
          ResearchAnswers(),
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
        val applied = job.result.getOrElse(fail("the apply job has no result"))
        assertEquals(applied.applied, WireBundle.Ok.passed)
        assert(applied.replanChanges.forall(_.shown == "0"), writeToString(applied))
        val merged = figures(home)
        val arrived = sent.keySet.diff(held.keySet)
        assertEquals(merged.keySet, sent.keySet ++ held.keySet)
        val assetCounts = DataOracle
          .json(writeToString(applied))
          .asObject
          .flatMap(_("counts"))
          .flatMap(_.asArray)
          .toVector
          .flatten
          .find(count => count.asObject.flatMap(_("kind")).flatMap(_.asString).contains("asset"))
          .getOrElse(fail(writeToString(applied)))
        assertEquals(
          assetCounts.asObject.flatMap(_("inserted")).flatMap(_.asNumber).flatMap(_.toInt),
          Some(arrived.size)
        )
        held.foreach { (uid, figure) =>
          if !sent.contains(uid) then assertEquals(merged.get(uid), Some(figure), s"home's own figure $uid")
        }
        val renamed = sent.collect {
          case (uid, figure)
              if held.exists((other, local) => other != uid && local.name == figure.name && local.sha != figure.sha) =>
            uid
        }.toSet
        assert(renamed.nonEmpty, "src's upload collides with home's figure of the same name")
        sent.foreach { (uid, figure) =>
          val landed = merged.getOrElse(uid, fail(s"src's figure $uid"))
          assertEquals((landed.sha, landed.caption), (figure.sha, figure.caption), s"src's figure $uid")
          if renamed(uid) then
            val (stem, extension) = figure.name.splitAt(figure.name.lastIndexOf('.'))
            assertNotEquals(landed.name, figure.name)
            assert(landed.name.startsWith(stem + "-") && landed.name.endsWith(extension), landed.name)
          else assertEquals(landed.name, figure.name, s"src's figure $uid")
        }
        assertEquals(merged.values.map(_.name).toSet.size, merged.size)
        val links = linked(home)
        assertEquals(links.keySet, (sentLinks.keySet ++ heldLinks.keySet).diff(deleted))
        def homeName(world: Map[String, MediaMergeApplySuite.Figure], name: String): String =
          world
            .collectFirst { case (uid, figure) if figure.name == name => merged(uid).name }
            .getOrElse(fail(s"no figure $name"))
        links.foreach { (uid, link) =>
          val origin = sentLinks.get(uid).map(sent -> _).orElse(heldLinks.get(uid).map(held -> _))
          val (world, before) = origin.getOrElse(fail(s"link $uid"))
          assertEquals(
            link,
            MediaMergeApplySuite.Link(figure = homeName(world, before.figure), target = before.target),
            uid
          )
        }
        assert(
          sentLinks.exists((uid, link) => links.contains(uid) && renamed.exists(sent(_).name == link.figure)),
          "a link of the renamed figure follows it"
        )
        assertEquals(counted(home, "media_links"), 0)
        assertEquals(counted(home, "media_checks"), 0)
      }
    }

object MediaMergeApplySuite:
  object Text extends Newtype[String, Pure]:
    def of(value: String): Text.T = carry(value)

  final case class Figure(name: String, sha: String, caption: String)
  final case class Link(figure: String, target: String)

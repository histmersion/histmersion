package com.histmersion
package server

import api.catalogue.events.Event as WireEvent
import api.catalogue.evidence.{Attestation as WireAttestation, EventLinks as WireLinks, EvidenceOperations, PatchBody}
import api.catalogue.gazetteer.{Gazetteer as WireGazetteer, GazetteerOperations}
import api.catalogue.periods.{Dataset as WireDataset, PeriodsOperations}
import api.catalogue.places.Place as WirePlace
import api.data.exchange.{Bundle as WireBundle, Merge as WireMerge, MergeHistory as WireHistory}
import api.library.sources.Put as WirePut
import domain.automation.worklists.{MergeFollowUps, PostgresQueueRepository, QueueService}
import domain.catalogue.data.CatalogueProtocol
import domain.catalogue.events.{Event, EventMerge, EventsControllers, GeometryCodec}
import domain.catalogue.evidence.EvidenceControllers
import domain.catalogue.exchange.CatalogueAuxiliary
import domain.catalogue.gazetteer.{CatalogueJobs, GazetteerControllers, GazetteerService}
import domain.catalogue.periods.{Dataset, HistoricalPeriod, PeriodoDataset, PeriodsControllers, PeriodsSources}
import domain.catalogue.places.{Place, PlacesControllers}
import domain.kernel.creator.Creator
import domain.kernel.database.Transactor
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import domain.library.{Citekey, WritingControllers}
import domain.library.acquisition.{AssessmentService, PostgresAssessmentRepository}
import domain.library.data.LibraryProtocol
import domain.library.sources.{Body, PostgresSourceRepository, Samples, Source, SourceService}
import domain.media.assets.Bytes
import domain.research.articles.{ArticleService, PostgresArticleRepository, ResearchReferrer}
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import plugin.api.{CatalogueQuery, Http, Plugin, Year as PluginYear}
import server.data.{IdentityContribution, IdentityProtocol}
import util.data.backup.Backup
import util.data.exchange.{
  Bundle,
  BundleEncoding,
  BundlePlan,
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
  PostgresHistoryRepository,
  Report,
  Resolution,
  Session,
  Span,
  StoredApplyJournal,
  StoredBundles,
  StoredPlans,
  YamlResolution
}
import util.data.maintenance.Permit
import util.data.registry.Registry
import util.database.{DatabaseSettings, Schema, SharedMemory, SharedState, SharedTransactor, Writes}
import util.identity.{Ids, Origin, OriginService, Record, Tombstone}
import util.jobs.{JobsControllers, JobService, MergeApplyRuns, PostgresJobRepository}
import util.plugins.ProviderCalled
import util.plugins.guard.Guarded
import util.runtime.{Live, Scope}
import util.storage.{Files, Location, Root}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*
import munit.FunSuite

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Clock, Duration, Instant, ZoneId, ZoneOffset}
import java.util.{Locale, Random, UUID}
import java.util.concurrent.atomic.{AtomicLong, AtomicReference}
import java.util.zip.GZIPInputStream

import scala.concurrent.duration.Duration as ScalaDuration
import scala.io.Source as Resource
import scala.util.Try
import scala.util.matching.Regex

final class CatalogueReplaySuite extends FunSuite:
  import CatalogueContributionSuite.{fixture, rows, Twin, World}

  override val munitTimeout: ScalaDuration = ScalaDuration(5, "min")

  private val codec = BundleEncoding.withManifests(ManifestEncoding())
  private val registry = Registry
    .from(Vector(LibraryProtocol.contribution, CatalogueProtocol.contribution, IdentityProtocol.contribution))
    .fold(problem => fail(problem.toString), identity)
  private def right[A](value: Either[Problems, A]): A = value.fold(problems => fail(problems.toString), identity)

  private def resource(name: String): String =
    val source = Resource.fromResource(name)
    try source.mkString
    finally source.close()

  final private class Input(bytes: Vector[Byte]) extends Bundle.Input:
    private val at = AtomicLong(0L)
    def next(): Either[Problems, Option[Vector[Byte]]] =
      val offset = at.getAndAdd(4096L).toInt
      Right(Option.when(offset < bytes.size)(bytes.slice(offset, offset + 4096)))

  private def stored(world: World^, instance: Bundle.Instance, clock: Clock): StoredBundles^ =
    val source = BundleWiring.source(
      registry,
      Vector(world.library, world.carried, IdentityContribution(world.identities, codec)),
      OriginService.InMemory(
        Some(Origin(instance.id, instance.label, Record.Time.lift.carried(Bundle.Time.now(clock))))
      ),
      Schema.Version("116"),
      Bundle.PageSize(2)
    )
    StoredBundles(
      Files.inMemory(Location.Bundles),
      source,
      Bundle.Settings(
        Root("bundles"),
        Duration.ofDays(1),
        Bundle.PageSize(2),
        Bundle.Chunk(4096),
        upload = Bundle.Bytes(10485760L),
        record = Bundle.Bytes(1048576L),
        manifest = Bundle.Bytes(1048576L)
      ),
      Schema.Version("116"),
      codec,
      clock
    )

  private def exported(archives: StoredBundles^): Vector[Byte] =
    val bytes = Vector.newBuilder[Byte]
    val output = new Bundle.Output:
      def write(part: Vector[Byte]): Either[Problems, Unit] =
        bytes ++= part
        Right(())
    val _ = right(archives.write(Bundle.Scope(None), output))
    bytes.result()

  private def snapshots(
      world: World^,
      here: Bundle.Instance,
      ledger: Map[Id[Record], MergePlanner.LedgerEntry]
  ): MergePlanner.Snapshots^ =
    val foundation = new MergeRule.Set.Foundation:
      def detached: Either[Problems, MergeRule.Set.Base] = world.identities
        .snapshot(None)
        .map(state =>
          MergeRule.Set.Base(
            here,
            state.redirects.map(row => row.retired -> row.current).toMap,
            ledger,
            state.tombstones.map(_.record).toSet,
            Set.empty,
            Map.empty,
            Vector.empty
          )
        )
    right(
      MergeRule.Set
        .of(registry, Vector(world.library, world.carried, IdentityContribution(world.identities, codec)), foundation)
    )

  private def retired(world: World^, kind: Kind, label: String, clock: Clock): Tombstone =
    val row = rows(world.carried, kind.entry, Bundle.Scope(None))
      .map(row => DataOracle.json(Text.raw(row.payload)))
      .find(row => DataOracle.text(row, "id") == label)
      .getOrElse(fail(s"missing retiring $label"))
    Tombstone(
      Id.of[Record](UUID.fromString(DataOracle.text(row, "uid"))),
      kind.record,
      Id.of[Origin](UUID.fromString(DataOracle.text(row, "origin"))),
      Record.Time.lift.carried(Bundle.Time.now(clock))
    )

  private def named(world: World^, places: Map[String, String]): Vector[(String, String)] =
    val sources = rows(world.library, Kind.Source.entry, Bundle.Scope(None))
      .map(row => DataOracle.json(Text.raw(row.payload)))
      .map(row => DataOracle.text(row, "uid") -> DataOracle.text(row, "citekey"))
      .toMap
    Vector(world.library, world.carried).flatMap { owner =>
      owner.entries.flatMap(entry =>
        entry.record.toVector.flatMap { kind =>
          rows(owner, entry.name, Bundle.Scope(None)).map { row =>
            val value = DataOracle.json(Text.raw(row.payload))
            val label = if kind == Kind.Source then DataOracle.text(value, "citekey")
            else if kind == Kind.Attestation then
              val target = DataOracle.text(value, "targetId")
              sources(DataOracle.text(value, "sourceUid")) + ":" +
                (if DataOracle.text(value, "targetType") == "place" then places.getOrElse(target, target) else target)
            else DataOracle.text(value, "id")
            DataOracle.text(value, "uid") -> s"${kind.record.shown}:$label"
          }
        }
      )
    }

  private def archive(bytes: Vector[Byte]): Map[String, Vector[Json]] =
    val input = GZIPInputStream(ByteArrayInputStream(bytes.toArray))
    try
      val found = Map.newBuilder[String, Vector[Json]]
      var ended = false
      while !ended do
        val header = input.readNBytes(512)
        assertEquals(header.length, 512)
        if header.forall(_ == 0.toByte) then ended = true
        else
          val name = String(header.take(100).takeWhile(_ != 0.toByte), UTF_8)
          val size = Integer.parseInt(String(header.slice(124, 136).takeWhile(_ != 0.toByte), UTF_8).trim, 8)
          assert(size >= 0 && size <= 1048576)
          val content = input.readNBytes(size)
          assertEquals(content.length, size)
          if name.endsWith(".ndjson") then
            val _ = found.addOne(name -> String(content, UTF_8).linesIterator.map(DataOracle.json).toVector)
          val padding = (512 - size % 512) % 512
          assertEquals(input.readNBytes(padding).length, padding)
      found.result()
    finally input.close()

  private def year(value: PluginYear): Year =
    Year.fromLong(value.plain.toLong).fold(problem => fail(problem.toString), identity)

  private def imported: Vector[Event.CatalogueRecord] =
    val guarded = Guarded(Duration.ofSeconds(5L), Samples.site.clock, ProviderCalled.Journal.none)
    val call = TestComposition.bundledPlugins.current.catalogues
      .filter(_.id.plain == "gvp")
      .map(guarded.catalogue)
      .headOption
      .getOrElse(fail("no GVP catalogue"))
    val http = new Http:
      def get(url: Http.Url, headers: Vector[Http.Header]): Either[Plugin.Failure, Http.Answer] =
        val _ = (url, headers)
        Right(
          Http.Answer(
            Http.Answer.Status(200),
            Map.empty,
            Http.Answer.Body.of(IArray.from(resource("events/gvp.json").getBytes(UTF_8)))
          )
        )
    val report = call.imported(CatalogueQuery(Some(PluginYear(-2000)), PluginYear(-1000)), http, PluginYear(2026))
    assertEquals(report.failure, None)
    assertEquals(report.refused, Vector.empty)
    report.accepted
      .map(_.record)
      .map { value =>
        value
          .into[Event.CatalogueRecord]
          .withFieldConst(_.provider, Event.Catalogue("gvp"))
          .withFieldComputed(_.providerId, value => Event.CatalogueRecord.ProviderId.lift.carried(value.id))
          .withFieldComputed(_.url, value => Some(Event.CatalogueRecord.Url.lift.carried(value.url)))
          .withFieldComputed(_.label, value => Event.Label.lift.carried(value.label))
          .withFieldComputed(_.kind, value => Event.Kind.lift.carried(value.kind))
          .withFieldComputed(
            _.timeSpan,
            value =>
              Event.TimeSpan(
                notBefore = value.notBefore.map(year),
                beginBy = value.beginBy.map(year),
                endFrom = value.endFrom.map(year),
                notAfter = value.notAfter.map(year)
              )
          )
          .withFieldComputed(_.central, value => value.central.map(value => Event.Central.lift.carried(year(value))))
          .withFieldComputed(_.plusMinus, value => value.plusMinus.map(Event.PlusMinus.lift.carried(_)))
          .withFieldComputed(_.datingMethod, value => value.datingMethod.map(Event.DatingMethod.lift.carried(_)))
          .withFieldComputed(_.lat, value => value.lat.map(Place.Lat.lift.carried(_)))
          .withFieldComputed(_.lon, value => value.lon.map(Place.Lon.lift.carried(_)))
          .withFieldComputed(_.vei, value => value.vei.map(Event.CatalogueRecord.Vei.lift.carried(_)))
          .withFieldComputed(_.magnitude, value => value.magnitude.map(Event.CatalogueRecord.Magnitude.lift.carried(_)))
          .withFieldComputed(_.deaths, value => value.deaths.map(Event.CatalogueRecord.Deaths.lift.carried(_)))
          .withFieldComputed(_.historicity, value => Event.Historicity.lift.carried(value.historicity))
          .withFieldComputed(_.description, value => value.description.map(Event.Description.lift.carried(_)))
          .withFieldComputed(_.names, value => value.names.map(Event.Names.lift.carried(_)))
          .withFieldComputed(_.wikidata, value => value.wikidata.map(Event.Wikidata.lift.carried(_)))
          .withFieldComputed(_.group, value => value.group.map(Event.CatalogueRecord.Group.lift.carried(_)))
          .withFieldComputed(_.raw, value => value.raw.map(Event.CatalogueRecord.Raw.lift.carried(_)))
          .transform
      }
      .filter(record => record.timeSpan.outer.exists((from, to) => from.rawValue <= -1000L && to.rawValue >= -2000L))

  Vector(Twin.Memory -> false, Twin.Postgres -> false, Twin.Postgres -> true).foreach { (twin, applying) =>
    test(
      if applying then "postgres: the catalogue apply matches master through a real import and a persistent job"
      else s"${twin.label}: native catalogue bundles reproduce all three original plan rounds"
    ):
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      given Granted.SettingsRead = Granted.SettingsRead(Principal.Local)
      given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Creator = Creator.Unattributed(Creator.Surface.Rest)
      val requests = DataReplay.requests("CatalogueOracleSuite")
      val expected = archive(DataReplay.expected(requests(533)).body)
      val changed = archive(DataReplay.expected(requests(562)).body)
      val identities = (expected.valuesIterator.flatten ++ changed.valuesIterator.flatten)
        .flatMap(row => Vector("uid", "origin").flatMap(name => row.asObject.flatMap(_(name)).flatMap(_.asString)))
        .map(value => value -> value)
        .toMap
      val moment = AtomicReference(Instant.parse("2026-01-02T03:04:05Z"))
      val clock = new Clock:
        def instant(): Instant = moment.get()
        def getZone(): ZoneId = ZoneOffset.UTC
        override def withZone(zone: ZoneId): Clock = Clock.fixed(instant(), zone)
      val offered = AtomicReference(Vector.empty[UUID])
      val generated = AtomicLong(0L)
      val ids = new IdSource:
        def next[E](): Id[E] = Id.of[E](
          offered
            .getAndUpdate(_.drop(1))
            .headOption
            .getOrElse(
              UUID.nameUUIDFromBytes(s"catalogue-replay-unused-${generated.incrementAndGet()}".getBytes(UTF_8))
            )
        )
      val origin = Id.of[Origin](UUID.fromString(DataOracle.text(expected("entities/places.ndjson").head, "origin")))
      val site = Samples.site
        .modify(_.clock)
        .setTo(clock)
        .modify(_.ids)
        .setTo(ids)
        .modify(_.origin)
        .setTo(origin)
        .modify(_.chunk)
        .setTo(Body.Length(4000))
        .modify(_.passages)
        .setTo(TestComposition.passages)
      def uid(entry: String, label: String): UUID =
        val current = entry match
          case "places" if label == "zz_camp" => "zz_camp_north"
          case "events" if label == "zz_ash"  => "zz_ashfall"
          case _                              => label
        (changed(s"entities/$entry.ndjson") ++ expected(s"entities/$entry.ndjson"))
          .find(row => DataOracle.text(row, if entry == "sources" then "citekey" else "id") == current)
          .map(row => UUID.fromString(DataOracle.text(row, "uid")))
          .getOrElse(UUID.nameUUIDFromBytes(s"catalogue-replay-unused-$entry-$label".getBytes(UTF_8)))
      def offer(entry: String, labels: Vector[String]): Unit =
        offered.set(labels.map(label => uid(entry = entry, label = label)))
      val creation = Clock.fixed(
        Instant.parse(DataOracle.text(expected("entities/attestations.ndjson").head, "createdAt")),
        ZoneOffset.UTC
      )
      val bundleSettings = Bundle.Settings(
        Root("bundles"),
        Duration.ofDays(1),
        Bundle.PageSize(2),
        Bundle.Chunk(4096),
        upload = Bundle.Bytes(10485760L),
        record = Bundle.Bytes(1048576L),
        manifest = Bundle.Bytes(1048576L)
      )
      def transactor(world: World^): Transactor & SharedTransactor =
        world.postgres.getOrElse(fail("database replay"))
      def owned(world: World^, here: Id[Origin]): SourceService = SourceService(
        transactor(world),
        PostgresSourceRepository(),
        site.modify(_.origin).setTo(here),
        Source.Referrer.Registry(Vector(ResearchReferrer(PostgresArticleRepository(), clock)))
      )
      def articles(world: World^): ArticleService = ArticleService(transactor(world), PostgresArticleRepository())
      def bindings(world: World^, here: Id[Origin]) = Vector(
        BundleWiring.automation(
          transactor(world),
          world.transaction,
          owned(world, here),
          articles(world),
          Carried.Site(clock, ids, here)
        ),
        world.carried,
        BundleWiring.media(transactor(world), world.transaction, owned(world, here), articles(world), bundleSettings),
        world.library,
        BundleWiring.research(transactor(world), world.transaction, Bundle.Chunk(128)),
        IdentityContribution(world.identities, codec)
      )
      def archives(world: World^, here: Id[Origin]): StoredBundles^ =
        StoredBundles(
          Files.inMemory(Location.Bundles),
          BundleWiring.source(
            Composition.dataRegistry,
            bindings(world, here),
            OriginService.InMemory(Some(Origin(here, None, Record.Time.lift.carried(Bundle.Time.now(clock))))),
            Schema.Version("116"),
            Bundle.PageSize(2)
          ),
          bundleSettings,
          Schema.Version("116"),
          codec,
          clock
        )
      def whole(world: World^, here: Id[Origin]): MergePlanner.Snapshots^ =
        val history = MergeHistory(transactor(world), StoredPlans())
        right(
          MergeRule.Set.of(
            Composition.dataRegistry,
            bindings(world, here),
            new MergeRule.Set.Foundation:
              def detached: Either[Problems, MergeRule.Set.Base] =
                for
                  state <- world.identities.snapshot(None)
                  recorded <- history.snapshot
                yield MergeRule.Set.Base(
                  Bundle.Instance(here, None),
                  state.redirects.map(row => row.retired -> row.current).toMap,
                  recorded.ledger,
                  state.tombstones.map(_.record).toSet,
                  Set.empty,
                  recorded.remembered,
                  Vector.empty
                )
          )
        )
      def assessments(world: World^): AssessmentService =
        AssessmentService(transactor(world), PostgresAssessmentRepository(), clock)
      val homeOrigin = Id.of[Origin](
        UUID.fromString(
          DataOracle.text(
            DataOracle.field(DataOracle.json(String(DataReplay.expected(requests(565)).body.toArray, UTF_8)), "into"),
            "id"
          )
        )
      )
      fixture(twin, site, if applying then "m8_catalogue_apply_cat" else "m8_catalogue_replay", Some(creation)) {
        world =>
          fixture(
            twin,
            site,
            if applying then "m8_catalogue_apply_home" else "m8_catalogue_plan_home",
            Some(creation)
          ) { home =>
            val seed = PeriodsOperations.DatasetBody.lift.carried(Text.of(resource("periods/periodo-seed.json")))
            val periodSources =
              PeriodsSources(() => Right(seed), _ => fail("unexpected PeriodO download"), Vector.empty)
            val jobs = JobService.InMemory(SharedState(Map.empty), clock, ids)
            val files = TestComposition.gazetteerFiles
            def execute(index: Int, world: World^): Unit =
              val place = PlacesControllers(world.places, TestComposition.placesLimits)
              val event = EventsControllers(world.events, world.scope, TestComposition.eventsLimits, GeometryCodec())
              val evidence =
                EvidenceControllers(world.attestations, world.links, Live.fixed(event), TestComposition.eventsLimits)
              val periods = PeriodsControllers(world.periods, periodSources, TestComposition.periodsBounds)
              val runner = CatalogueJobs(
                jobs,
                world.gazetteer,
                files,
                world.periods,
                periodSources,
                TestComposition.periodsBounds,
                clock,
                TestComposition.gazetteerSettings
              )
              val gazetteer =
                GazetteerControllers(world.gazetteer, files, jobs, runner, TestComposition.gazetteerLimits)
              val request = requests(489 + index)
              val body = String(request.input.toArray, UTF_8)
              val _ = moment.updateAndGet(_.plusSeconds(1L))
              def placeId: WirePlace.Id =
                WirePlace.Id.lift.carried(Text.of(request.path.stripPrefix("/api/places/").takeWhile(_ != '/')))
              def eventId: WireEvent.Id =
                WireEvent.Id.lift.carried(Text.of(request.path.stripPrefix("/api/events/").takeWhile(_ != '/')))
              val deleted = index match
                case 14 | 15 => Some(retired(world, Kind.Place, placeId.shown, clock))
                case 31      => Some(retired(world, Kind.Event, eventId.shown, clock))
                case _       => None
              val result: Either[Problems, Any] = index match
                case 0 => periods.applySeed(None)
                case 1 =>
                  val parsed = right(
                    PeriodoDataset.parse(
                      PeriodsOperations.DatasetBody.lift.carried(Text.of(body)),
                      TestComposition.periodsBounds
                    )
                  )
                  offer(
                    "periods",
                    parsed.authorities.map(_.id.shown) ++ parsed.authorities.flatMap(_.periods.map(_.id.shown))
                  )
                  periods.imported(
                    Vector.empty,
                    Some(WireDataset.Local),
                    PeriodsOperations.DatasetBody.lift.carried(Text.of(body))
                  )
                case 2 | 3 =>
                  val features = DataOracle.array(DataOracle.json(body), "features")
                  offer("places", features.map(DataOracle.text(_, "@id")))
                  gazetteer.imported(
                    Some(if index == 2 then WireGazetteer.Kind("region") else WireGazetteer.Kind("site")),
                    None,
                    None,
                    GazetteerOperations.Document.lift.carried(Text.of(body))
                  )
                case 4 | 5 =>
                  if index == 4 then offer("places", Vector("zz_camp"))
                  place.addPlace(readFromString[WirePlace.AddBody](body))
                case 6       => world.gazetteer.buildHierarchy()
                case 8 | 9   => place.nameAdd(placeId, readFromString[WirePlace.NameBody](body))
                case 10 | 11 => place.nameRemove(placeId, readFromString[WirePlace.NameBody](body))
                case 12 | 13 => place.setOverride(placeId, readFromString[WirePlace.OverrideBody](body))
                case 14      => place.merge(placeId, readFromString[WirePlace.MergeBody](body))
                case 15      => place.remove(placeId, readFromString[WirePlace.RemoveBody](body))
                case 16      => place.rename(placeId, readFromString[WirePlace.RenameBody](body))
                case 17 | 18 =>
                  val key = request.path.stripPrefix("/api/sources/")
                  val findings =
                    expected("entities/findings.ndjson").filter(row => DataOracle.text(row, "id").startsWith(s"$key#"))
                  offered.set(
                    Vector(uid(entry = "sources", label = key)) ++ findings
                      .sortBy(row => DataOracle.text(row, "id"))
                      .map(row => UUID.fromString(DataOracle.text(row, "uid")))
                  )
                  world.sources.put(
                    Citekey.lift.parsed(Text.of(key)).toOption.get,
                    right(WritingControllers.domain(readFromString[WirePut](body))),
                    summon[Creator]
                  )
                case 19                          => world.gazetteer.rebuild(GazetteerService.ToleranceKm(10.0))
                case 23 | 24 | 25 | 26 | 27 | 28 =>
                  offer("events", Vector(eventId.shown))
                  event.put(eventId -> readFromString[WireEvent.Put](body))
                case 29 | 33 => event.patch(eventId -> readFromString[WireEvent.Patch](body))
                case 30      => event.rename(eventId -> readFromString[WireEvent.RenameBody](body))
                case 31      => event.delete(eventId)
                case 32      =>
                  val records = imported
                  offer("events", records.map(_.eventId.shown))
                  val creator = Creator.Automated(
                    Creator.Part.Known(Creator.Plugin("events-gvp")),
                    Creator.Part.Known(Creator.Workflow("event-import")),
                    Creator.Part.Known(Creator.Agent.Code),
                    Creator.Part.Known(Creator.Surface.Internal)
                  )
                  world.imports.save(
                    records.map(record =>
                      record -> EventMerge.Placement.New(record.eventId, EventMerge.Rationale.Fresh)
                    ),
                    None
                  )(using creator)
                case 34 | 35 | 36 | 37 | 38 =>
                  val input = readFromString[WireAttestation.Add](body)
                  val quoted = DataOracle.json(body).asObject.flatMap(_("quote")).flatMap(_.asString)
                  val kept =
                    expected("entities/attestations.ndjson").find(row =>
                      DataOracle.field(row, "quote").asString == quoted
                    )
                  kept.foreach { row =>
                    offered.set(Vector(UUID.fromString(DataOracle.text(row, "uid"))))
                  }
                  evidence.put(input)
                case 39           => evidence.patch(WireAttestation.Id(3L) -> readFromString[PatchBody](body))
                case 40 | 42 | 43 =>
                  expected("entities/attestations.ndjson")
                    .find(row => DataOracle.field(row, "quote").asString.contains("Battle of Zzhill"))
                    .foreach { row =>
                      offered.set(Vector(UUID.fromString(DataOracle.text(row, "uid"))))
                      moment.set(Instant.parse(DataOracle.text(row, "createdAt")))
                    }
                  evidence.applyLinks(
                    EvidenceOperations.EventId.lift.carried(eventId) -> readFromString[WireLinks.ApplyRequest](body)
                  )
                case 7 | 41 => Right(())
                case _      => fail(s"unsupported compact catalogue mutation: $index")
              if DataReplay.expected(request).status >= 400 then
                assert(result.isLeft, s"compact catalogue mutation $index")
              else
                assert(result.isRight, s"compact catalogue mutation $index: ${result.fold(_.toString, _ => "success")}")
              if result.isRight then deleted.foreach(value => right(world.identities.bury(value)))
            (0 to 43).filterNot(Set(20, 21, 22)).foreach(index => execute(index, world))
            if !applying then (1 to 43).filterNot(Set(20, 21, 22)).foreach(index => execute(index, home))
            else
              val _ = moment.updateAndGet(_.plusSeconds(1L))
              val imported = right(
                ImportWiring
                  .database(
                    transactor(home),
                    home.transaction,
                    Composition.dataRegistry,
                    whole(home, homeOrigin),
                    archives(home, homeOrigin),
                    owned(home, homeOrigin),
                    assessments(home),
                    Files.inMemory(Location.IngestOriginals),
                    Body.Length(4096),
                    Bytes.Limit(10485760),
                    GazetteerService.ToleranceKm(10d),
                    Live.fixed(bundleSettings),
                    Carried.Site(clock, ids, homeOrigin),
                    Permit()
                  )
                  .importFile(
                    Input(exported(archives(world, origin))),
                    MergePlans.Resolutions(Vector.empty, None),
                    MergeOracleFixture().settings,
                    Report.Preview.Apply,
                    summon[Creator]
                  )
              )
              assert(imported.mergeId.nonEmpty)
            def compare(index: Int, scope: Bundle.Scope, world: World^): Unit =
              val wantedArchive = archive(DataReplay.expected(requests(index)).body)
              world.carried.entries.foreach { entry =>
                val actual = rows(world.carried, entry.name, scope).map(row =>
                  OracleAnswer(identities)
                    .of(200, Text.raw(right(codec.stamped(entry, row.payload, Bundle.File.Lines(1)))))
                )
                val wanted =
                  wantedArchive(entry.name.toString).map(row => OracleAnswer(identities).of(200, writeToString(row)))
                assertEquals(actual, wanted, s"compact request $index, ${entry.name}")
              }
            compare(533, Bundle.Scope(None), world)
            compare(533, Bundle.Scope(None), home)
            val from = Bundle.Instance(origin, None)
            val bundles = stored(world, from, clock)
            val shared = exported(bundles)
            val settings = MergeOracleFixture().settings
            val initial = right(
              bundles.read(Input(shared))(opened =>
                Right(
                  MergePlanner.Request(
                    opened.manifest,
                    opened.entries,
                    Vector.empty,
                    None,
                    settings,
                    problems = opened.problems
                  )
                )
              )
            )
            val sharedSnapshots = snapshots(world, from, Map.empty)
            val detached = right(world.transaction.readOnly(sharedSnapshots.detached(initial)))
            val base = right(sharedSnapshots.materialized(initial, detached))
            val ledger = base.runs.foreign
              .map(line =>
                line.foreign -> MergePlanner.LedgerEntry(
                  line.uid,
                  BundlePlan.Ledger(line.foreignRev, Option.when(line.presence == BundlePlan.Presence.Live)(line.rev))
                )
              )
              .toMap
            val cutoff = right(world.carried.metadata(Bundle.Scope(None))).asOf.get
            def diverge(index: Int, world: World^): Unit =
              val place = PlacesControllers(world.places, TestComposition.placesLimits)
              val event = EventsControllers(world.events, world.scope, TestComposition.eventsLimits, GeometryCodec())
              val evidence =
                EvidenceControllers(world.attestations, world.links, Live.fixed(event), TestComposition.eventsLimits)
              val request = requests(index)
              val body = String(request.input.toArray, UTF_8)
              val _ = moment.updateAndGet(_.plusSeconds(1L))
              def placeId: WirePlace.Id =
                WirePlace.Id.lift.carried(Text.of(request.path.stripPrefix("/api/places/").takeWhile(_ != '/')))
              def eventId: WireEvent.Id =
                WireEvent.Id.lift.carried(Text.of(request.path.stripPrefix("/api/events/").takeWhile(_ != '/')))
              def assigned(entry: String, labels: Vector[String]): Unit =
                if index < 547 then
                  offered.set(
                    labels.map(label => UUID.nameUUIDFromBytes(s"catalogue-home-$entry-$label".getBytes(UTF_8)))
                  )
                else offer(entry, labels)
              val deleted = Option.when(index == 551)(retired(world, Kind.Place, placeId.shown, clock))
              request.setup.foreach { action =>
                DataOracle.array(action, "operations").foreach { operation =>
                  DataOracle.text(operation, "operation") match
                    case "place-site-type" =>
                      val _ = right(
                        world.siteTypes(
                          Vector(
                            CatalogueAuxiliary.SiteType(
                              Place.Id.lift.carried(Text.of(DataOracle.text(operation, "id"))),
                              Some(Place.Entry.SiteType.lift.carried(Text.of(DataOracle.text(operation, "siteType")))),
                              Some(Bundle.Time.now(clock))
                            )
                          )
                        )
                      )
                    case "period-create" =>
                      val label = DataOracle.text(operation, "id")
                      assigned("periods", Vector(label))
                      def bound(field: String): Year = Year
                        .fromLong(
                          DataOracle
                            .field(operation, field)
                            .asNumber
                            .flatMap(_.toLong)
                            .getOrElse(fail(s"missing $field"))
                        )
                        .fold(problem => fail(problem.toString), identity)
                      val _ = right(
                        world.periods.write(
                          Vector(
                            HistoricalPeriod(
                              HistoricalPeriod.Id.lift.carried(Text.of(label)),
                              HistoricalPeriod.Label.lift.carried(Text.of(DataOracle.text(operation, "label"))),
                              None,
                              right(Span.from(start = Some(bound("from")), end = Some(bound("to")))),
                              Some(HistoricalPeriod.Region.lift.carried(Text.of(DataOracle.text(operation, "region")))),
                              None,
                              None
                            )
                          ),
                          Dataset.Local
                        )(using Creator.unrecorded)
                      )
                    case name => fail(s"unsupported compact setup operation: $name")
                }
              }
              val result: Either[Problems, Any] = index match
                case 548 if world.database.nonEmpty =>
                  FrozenImportReplay.correctedHere(
                    world.database.getOrElse(fail("database replay")),
                    request,
                    heading = "== cat: imported event corrected",
                    names = named(world, Map.empty).toMap ++ Map(from.id.shown -> "instance:xcat"),
                    clock = clock
                  )
                  Right(())
                case 536 | 537 | 547 | 548 => event.patch(eventId -> readFromString[WireEvent.Patch](body))
                case 538 | 549             =>
                  evidence.applyLinks(
                    EvidenceOperations.EventId.lift.carried(eventId) -> readFromString[WireLinks.ApplyRequest](body)
                  )
                case 550                         => place.rename(placeId, readFromString[WirePlace.RenameBody](body))
                case 551                         => place.merge(placeId, readFromString[WirePlace.MergeBody](body))
                case 552                         => event.rename(eventId -> readFromString[WireEvent.RenameBody](body))
                case 541 | 542 | 553 | 556 | 557 =>
                  assigned("events", Vector(eventId.shown))
                  event.put(eventId -> readFromString[WireEvent.Put](body))
                case 539 | 540 | 554 | 555 =>
                  assigned("places", Vector(DataOracle.text(DataOracle.json(body), "id")))
                  place.addPlace(readFromString[WirePlace.AddBody](body))
                case 543 | 544 | 558 | 559 =>
                  val key = request.path.stripPrefix("/api/sources/")
                  if index < 547 then
                    val value = DataOracle.field(
                      DataOracle.json(String(DataReplay.expected(request).body.toArray, UTF_8)),
                      "source"
                    )
                    offered.set(Vector(UUID.fromString(DataOracle.text(value, "uid"))))
                  else offer("sources", Vector(key))
                  world.sources.put(
                    Citekey.lift.parsed(Text.of(key)).toOption.get,
                    right(WritingControllers.domain(readFromString[WirePut](body))),
                    summon[Creator]
                  )
                case 545 | 546 | 560 | 561 =>
                  val quote = DataOracle.text(DataOracle.json(body), "quote")
                  if index < 547 then
                    offered.set(Vector(UUID.nameUUIDFromBytes(s"catalogue-home-attestation-$quote".getBytes(UTF_8))))
                  else
                    val record =
                      changed("entities/attestations.ndjson").find(row => DataOracle.text(row, "quote") == quote).get
                    offered.set(Vector(UUID.fromString(DataOracle.text(record, "uid"))))
                  evidence.put(readFromString[WireAttestation.Add](body))
                case _ => fail(s"unsupported compact divergence: $index")
              assert(result.isRight, s"compact catalogue mutation $index: ${result.fold(_.toString, _ => "success")}")
              deleted.foreach(value => right(world.identities.bury(value)))
            val homeWindow = moment.get()
            if applying then moment.set(homeWindow.plusSeconds(100L))
            (547 to 561).foreach(index => diverge(index, world))
            val catEnd = moment.get()
            compare(562, Bundle.Scope(None), world)
            compare(563, Bundle.Scope(Some(cutoff)), world)
            val original = DataOracle.json(String(DataReplay.expected(requests(565)).body.toArray, UTF_8))
            val into = Bundle.Instance(
              Id.of[Origin](UUID.fromString(DataOracle.text(DataOracle.field(original, "into"), "id"))),
              None
            )
            val writing = home.rebinding.at(site.modify(_.origin).setTo(into.id))
            val receiving: World^ = home
              .modify(_.sources)
              .setTo(writing.sources)
              .modify(_.places)
              .setTo(writing.places)
              .modify(_.events)
              .setTo(writing.events)
              .modify(_.attestations)
              .setTo(writing.attestations)
              .modify(_.links)
              .setTo(writing.links)
              .modify(_.periods)
              .setTo(writing.periods)
            if applying then moment.set(homeWindow)
            (536 to 546).foreach(index => diverge(index, receiving))
            if applying then moment.set(catEnd)
            val current = snapshots(receiving, into, ledger)
            val planner = receiving.planning match
              case Some(state) => MergePlanner.InMemory(state, current)
              case None        => MergePlanner(receiving.transaction, current)
            val plans = receiving.planning match
              case Some(_) => MergePlans.InMemory(planner, current, bundles)
              case None    => MergePlans(planner, current, bundles)
            val bundle = exported(bundles)
            val permit = Permit()
            val kept = BundleService(bundles, permit)
            val uploaded = right(kept.upload(Input(bundle))(using Granted.SettingsWrite(Principal.Local)))
            assertEquals(uploaded.problems, Vector.empty)
            val memory = SharedMemory()
            val controller = MergeControllers(
              kept,
              plans,
              Session.Service.InMemory(memory.cell(Map.empty), clock, permit),
              YamlResolution(),
              Live.fixed(settings),
              ServerAnswers()
            )
            def publicPlan(answers: Vector[PlanQuestions.Answer]): WireMerge.Plan = right(
              controller.plan(
                WireMerge.Plan.Request(
                  WireBundle.Digest.lift.carried(uploaded.sha256),
                  Some(MergeEncoding(ServerAnswers()).resolution(Resolution(answers, None, None))),
                  resolutionFile = None,
                  resolve = None,
                  editions = None,
                  all = None
                )
              )(using Granted.SettingsRead(Principal.Local))
            )
            def plan(answers: Vector[PlanQuestions.Answer]): MergePlanner.Result = right(
              plans.planFile(Input(bundle), MergePlans.Resolutions(answers, None), settings)(using
                Granted.SettingsRead(Principal.Local)
              )
            )
            val before = exported(stored(receiving, into, clock))
            val first = plan(Vector.empty)
            val actualIssues = DataOracle.array(MergeOracleView.plan(first, Vector.empty), "issues")
            val originalIssues = DataOracle.array(original, "issues")
            def labels(value: Json): Vector[String] =
              Vector(DataOracle.text(value, "kind")) ++ Vector("left", "right").map(side =>
                DataOracle.field(value, side).asObject.flatMap(_("label")).flatMap(_.asString).getOrElse("?")
              )
            val known = originalIssues.map(value => DataOracle.text(value, "id") -> labels(value)).toMap
            def answers(index: Int): Vector[PlanQuestions.Answer] =
              val resolutions =
                DataOracle.field(DataOracle.json(String(requests(index).input.toArray, UTF_8)), "resolutions")
              DataOracle.array(resolutions, "resolve").map { value =>
                val target = actualIssues
                  .find(issue => labels(issue) == known(DataOracle.text(value, "issue")))
                  .getOrElse(fail("missing resolved issue"))
                PlanQuestions.Answer(
                  readFromString[PlanQuestions.Id](writeToString(DataOracle.field(target, "id"))),
                  right(
                    PlanQuestions.Choice
                      .read(readFromString[PlanQuestions.Text](writeToString(DataOracle.field(value, "decision"))))
                  ),
                  None
                )
              }
            val finalPlaces =
              first.rows.filter(_.line.kind == Kind.Place).map(row => row.line.uid.shown -> row.line.label.shown).toMap
            val renamedPlaces = rows(receiving.carried, Kind.Place.entry, Bundle.Scope(None))
              .map(row => DataOracle.json(Text.raw(row.payload)))
              .flatMap(row =>
                finalPlaces.get(DataOracle.text(row, "uid")).map(label => DataOracle.text(row, "id") -> label)
              )
              .toMap
            val names = (named(world, Map.empty) ++ named(receiving, renamedPlaces)).distinctBy(_._1).toMap ++
              Map(origin.shown -> "instance:xcat", into.id.shown -> "instance:xhome")
            Vector(565, 566, 567).zipWithIndex.foreach { (index, round) =>
              val resolved = if round == 0 then Vector.empty else answers(index)
              val result = if round == 0 then first else plan(resolved)
              val heading = s"# the plan, round ${round + 1}"
              val lines = DataOracle.resource("catalogue/exchange.txt").linesIterator.toVector
              val start = lines.indexOf(heading)
              assert(start >= 0)
              val golden = lines.drop(start + 1).takeWhile(!_.startsWith("# ")).mkString("\n")
              val actual = DomainPlanOracle(names, titleInIds = true)
                .wire(publicPlan(resolved), MergeOracleView.plan(result, resolved))
              assertEquals(
                actual,
                "200 " + golden.stripSuffix("\n"),
                heading
              )
              val block = s"$heading\n${actual.drop(4)}\n"
              assertEquals(
                DataOracle.replaySection(answer = "catalogue/exchange.txt", heading = heading, actual = block),
                Right(block)
              )
              assertEquals(plan(resolved).hash, result.hash)
            }
            assertEquals(exported(stored(receiving, into, clock)), before)
            if applying then
              val _ = moment.updateAndGet(_.plusSeconds(1L))
              val full = archives(world, origin)
              val wholeBundle = exported(full)
              val current = whole(receiving, into.id)
              val wholePlans = MergePlans(MergePlanner(receiving.transaction, current), current, full)
              val wholeKept = BundleService(full, permit)
              val wholeUploaded = right(wholeKept.upload(Input(wholeBundle)))
              assertEquals(wholeUploaded.problems, Vector.empty)
              val wholeController = MergeControllers(
                wholeKept,
                wholePlans,
                Session.Service.InMemory(SharedMemory().cell(Map.empty), clock, permit),
                YamlResolution(),
                Live.fixed(settings),
                ServerAnswers()
              )
              val issued = Vector(565, 566, 567)
                .map(index => if index == 565 then Vector.empty else answers(index))
                .map(answered =>
                  DataOracle.json(
                    writeToString(
                      right(
                        wholeController.plan(
                          WireMerge.Plan.Request(
                            WireBundle.Digest.lift.carried(wholeUploaded.sha256),
                            Some(MergeEncoding(ServerAnswers()).resolution(Resolution(answered, None, None))),
                            resolutionFile = None,
                            resolve = None,
                            editions = None,
                            all = None
                          )
                        )
                      )
                    )
                  )
                )
              val resolved = answers(567)
              val resolution = MergeEncoding(ServerAnswers()).resolution(Resolution(resolved, None, None))
              val core =
                right(wholePlans.planFile(Input(wholeBundle), MergePlans.Resolutions(resolved, None), settings))
              val appliedSite = Carried.Site(clock, ids, into.id)
              val application = ImportWiring.applying(
                transactor(receiving),
                receiving.transaction,
                Composition.dataRegistry,
                current,
                full,
                owned(receiving, into.id),
                assessments(receiving),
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
                MergeWiring.FollowUps(
                  MergeFollowUps(
                    QueueService(transactor(receiving), PostgresQueueRepository(), appliedSite),
                    receiving.transaction
                  ),
                  receiving.identities,
                  appliedSite
                )
              )
              val applyJobs = MergeApplyJobs(
                MergeApplyRuns(
                  JobService(transactor(receiving), PostgresJobRepository(), clock, Ids(clock, Random(89))),
                  receiving.transaction
                ),
                application,
                wholeKept,
                wholeController,
                Live.fixed(settings),
                Live.fixed(Duration.ofSeconds(30)),
                TestComposition(
                  LibraryOracleServer.bundled,
                  Vector.empty,
                  TestComposition.owner
                ).composition.authorizer,
                Writes.open,
                ServerAnswers(),
                clock,
                JobsControllers.info
              )
              val job = Scope.supervisedWith(applyJobs) {
                given Granted.SettingsRead = Granted.SettingsRead(Principal.Local)
                given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
                val _ = Scope.fork(applyJobs.run())
                right(
                  applyJobs.start(
                    WireMerge.Apply.Request(
                      WireBundle.Digest.lift.carried(wholeUploaded.sha256),
                      WireMerge.Hash.lift.carried(core.hash),
                      Some(resolution),
                      None,
                      None,
                      None
                    ),
                    Creator.Unattributed(Creator.Surface.Rest)
                  )
                )
              }
              assertEquals(job.state, WireMerge.Apply.State.Done, writeToString(job))
              def settled(world: World^): DatabaseSettings = world.database.getOrElse(fail("database replay"))
              def recordsOf(world: World^): Vector[(String, String)] =
                CatalogueReplaySuite.namings.flatMap(statement =>
                  BundleImportRows.query(settled(world), statement).map { row =>
                    val values = DataOracle.json(row).asArray.getOrElse(fail(row))
                    values(0).asString.getOrElse(fail(row)) -> values(1).asString.getOrElse(fail(row))
                  }
                )
              val seen = (recordsOf(world) ++ recordsOf(receiving)).distinctBy(_._1).toMap ++
                Map(origin.shown -> "instance:xcat", into.id.shown -> "instance:xhome") ++
                CatalogueReplaySuite.issueNames(issued)
              val history = HistoryControllers(
                History(transactor(receiving), PostgresHistoryRepository(), receiving.historical.names),
                Live.fixed(
                  History.Settings(
                    listLimit = Bundle.PageSize(100),
                    ledgerLimit = Bundle.PageSize(1000),
                    History.Characters(80)
                  )
                ),
                ServerAnswers()
              )
              val steps = DataOracle.steps.filter(_.answer == "catalogue/exchange.txt")
              def compared(heading: String, body: String): (String, Option[String]) =
                val lines = DataOracle.resource("catalogue/exchange.txt").linesIterator.toVector
                val golden = lines.drop(lines.lastIndexOf(heading) + 1).takeWhile(!_.startsWith("# ")).mkString("\n")
                val actual = "200 " + CatalogueReplaySuite.recorded(body = body, seen, golden = golden.drop(4))
                val block = s"$heading\n$actual\n"
                steps.filter(_.heading == heading).map(_.id).mkString -> Option
                  .when(actual != golden)(s"$heading\nexpected:\n$golden\nactual:\n$actual")
                  .orElse(
                    DataOracle
                      .replaySection(answer = "catalogue/exchange.txt", heading = heading, actual = block)
                      .left
                      .toOption
                  )
              val applied = job.result.getOrElse(fail("the apply job has no result"))
              val reference =
                readFromString[WireHistory.Reference](writeToString(applied.mergeId.getOrElse(fail("merge id"))))
              val start = steps.indexWhere(_.heading == "# home's rows")
              val tables = CatalogueReplaySuite.tables.zipWithIndex.map { (table, index) =>
                val step = steps(start + 1 + index)
                val expected = DataOracle.block(step, steps.lift(start + 2 + index))
                val found = BundleImportRows
                  .query(settled(receiving), s"""SELECT to_jsonb(x)::text FROM "$table" x""")
                  .map(row => CatalogueReplaySuite.row(row, seen))
                  .sorted
                val actual =
                  s"## $table ${found.size} rows\n" + found.mkString("", "\n", if found.isEmpty then "" else "\n")
                step.id -> Option
                  .when(actual != expected)(s"$table\nexpected: $expected\nactual: $actual")
                  .orElse(DataOracle.replay(step)(actual).left.toOption)
              }
              val results = Vector(
                compared(heading = "# applied", body = writeToString(job)),
                compared(
                  heading = "# merges",
                  body = writeToString(right(history.list(None)))(using WireHistory.Info.listingJson)
                ),
                compared(heading = "# the merge", body = writeToString(right(history.show(reference)))),
                compared(
                  heading = "# the ledger",
                  body = writeToString(right(history.ledger(WireHistory.Query(uid = None, merge = None, limit = None))))
                ),
                steps(start).id -> DataOracle.replay(steps(start))("# home's rows\n").left.toOption
              ) ++ tables
              val failing = results.filter(_._2.nonEmpty)
              assertEquals(failing.map(_._1), CatalogueReplaySuite.open, failing.flatMap(_._2).mkString("\n\n"))
              assert(
                CatalogueReplaySuite.open.forall(id => steps.exists(step => step.id == id && step.status == "notYet"))
              )
          }
      }
  }

  private object Text extends Newtype[String, Pure]:
    def of(value: String): Text.T = carry(value)
    def raw(value: Bundle.Payload): String = unwrap(lift.carried(value))

object CatalogueReplaySuite:
  def open: Vector[String] = Vector(
    "catalogue/exchange.txt:3432",
    "catalogue/exchange.txt:3794",
    "catalogue/exchange.txt:4331",
    "catalogue/exchange.txt:4357"
  )

  def tables: Vector[String] = Vector(
    "places",
    "place_names",
    "place_relations",
    "place_links",
    "place_types",
    "place_aliases",
    "periods",
    "events",
    "event_aliases",
    "event_datings",
    "event_edges",
    "event_participants",
    "event_catalogue",
    "event_link_candidates",
    "event_link_checks",
    "corrections",
    "attestations",
    "finding_places",
    "uid_aliases",
    "tombstones"
  )

  def namings: Vector[String] = Vector(
    "SELECT json_build_array(uid::text, 'source:' || citekey)::text FROM sources",
    "SELECT json_build_array(uid::text, 'finding:' || id)::text FROM findings",
    "SELECT json_build_array(uid::text, 'event:' || id)::text FROM events",
    "SELECT json_build_array(uid::text, 'place:' || id)::text FROM places",
    "SELECT json_build_array(uid::text, 'period:' || id)::text FROM periods",
    "SELECT json_build_array(uid::text, 'attestation:' || citekey || ':' || target_id)::text FROM attestations",
    "SELECT json_build_array(uid::text, 'tombstone:' || kind)::text FROM tombstones",
    "SELECT json_build_array(alias_uid::text, 'alias-of:' || uid::text)::text FROM uid_aliases"
  )

  def issueNames(plans: Vector[Json]): Map[String, String] =
    plans
      .flatMap(plan => DataOracle.array(plan, "issues"))
      .map { issue =>
        def text(field: String): Option[String] = issue.asObject.flatMap(_(field)).flatMap(_.asString)
        def label(side: String): Option[String] =
          issue.asObject.flatMap(_(side)).flatMap(_.asObject).flatMap(_("label")).flatMap(_.asString)
        val id = DataOracle.text(issue, "id")
        val title = text("title").mkString.take(40)
        val side = label("right").orElse(label("left")).mkString
        id -> s"${id.take(1)}-issue:${text("kind").mkString}:$side:$title"
      }
      .toMap

  private def uuid: Regex =
    "\\b[A-Z]-[0-9a-f]{8}\\b|[0-9a-f]{64}|[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}".r
  private def time: Regex = "\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}:\\d{2}(?:\\.\\d+)?(?:Z|[+-]\\d{2}(?::?\\d{2})?)?".r
  private def added: Regex = "(\"added(?:Date|_date)\" ?: ?)\"\\d{4}-\\d{2}-\\d{2}\"".r
  private def planned: Regex = "plan [0-9a-f]{8}\\b".r
  private def duration: Regex = "(\"(?:durationMs|elapsedMs|tookMillis|ageSeconds)\" ?: ?)\\d+".r
  private def stamp: Regex = "\\d{8}T\\d{6}Z(?:-\\d+)?".r
  private def short: Regex = "(?<![-\\w])[0-9a-f]{8}(?![-\\w])".r
  private def sha256: Regex = "\\b[0-9a-f]{64}\\b".r
  private def hashOrdered: Set[String] = Set("issues", "resolve", "remembered")

  private def digested(value: Json): Json = value match
    case Json.Obj(fields) =>
      Json.Obj(JsonObject(fields.fields.map { (name, inner) =>
        val digest = name.toLowerCase(Locale.ROOT).matches(".*(rev|hash)(_?(after|before))?")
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
    def identified(found: Regex.Match): String =
      Regex.quoteReplacement(
        Option(found.matched).fold("UUID")(matched =>
          names.getOrElse(matched, if matched.length != 36 then matched else "UUID")
        )
      )
    def shortened(found: Regex.Match): String =
      Regex.quoteReplacement(Option(found.matched).flatMap(names.get).getOrElse("SHORT"))
    val named = uuid.replaceAllIn(text, identified)
    val timed = duration.replaceAllIn(added.replaceAllIn(time.replaceAllIn(named, "TS"), "$1\"DAY\""), "$1N")
    val stamped = sha256.replaceAllIn(stamp.replaceAllIn(planned.replaceAllIn(timed, "plan PLAN"), "STAMP"), "SHA256")
    short.replaceAllIn(stamped, shortened)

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

package com.histmersion
package server

import api.catalogue.events.Event as WireEvent
import api.catalogue.evidence.{Attestation as WireAttestation, EventLinks as WireLinks, EvidenceOperations, PatchBody}
import api.catalogue.gazetteer.{Gazetteer as WireGazetteer, GazetteerOperations}
import api.catalogue.periods.{Dataset as WireDataset, PeriodsOperations}
import api.catalogue.places.Place as WirePlace
import api.data.exchange.{Bundle as WireBundle, Merge as WireMerge}
import api.library.sources.Put as WirePut
import domain.catalogue.data.CatalogueProtocol
import domain.catalogue.events.{Event, EventMerge, EventsControllers, GeometryCodec}
import domain.catalogue.evidence.EvidenceControllers
import domain.catalogue.exchange.CatalogueAuxiliary
import domain.catalogue.gazetteer.{CatalogueJobs, GazetteerControllers, GazetteerService}
import domain.catalogue.periods.{Dataset, HistoricalPeriod, PeriodoDataset, PeriodsControllers, PeriodsSources}
import domain.catalogue.places.{Place, PlacesControllers}
import domain.kernel.creator.Creator
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import domain.library.{Citekey, WritingControllers}
import domain.library.data.LibraryProtocol
import domain.library.sources.{Body, Samples}
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import plugin.api.{CatalogueQuery, Http, Plugin, Year as PluginYear}
import server.data.{IdentityContribution, IdentityProtocol}
import util.data.exchange.{
  Bundle,
  BundleEncoding,
  BundlePlan,
  BundleService,
  Kind,
  ManifestEncoding,
  MergeControllers,
  MergeEncoding,
  MergePlanner,
  MergePlans,
  MergeRule,
  PlanQuestions,
  Resolution,
  Session,
  Span,
  StoredBundles,
  YamlResolution
}
import util.data.maintenance.Permit
import util.data.registry.Registry
import util.database.{Schema, SharedMemory, SharedState}
import util.identity.{Origin, OriginService, Record, Tombstone}
import util.jobs.JobService
import util.plugins.ProviderCalled
import util.plugins.guard.Guarded
import util.runtime.Live
import util.storage.{Files, Location, Root}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*
import munit.FunSuite

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Clock, Duration, Instant, ZoneId, ZoneOffset}
import java.util.UUID
import java.util.concurrent.atomic.{AtomicLong, AtomicReference}
import java.util.zip.GZIPInputStream

import scala.concurrent.duration.Duration as ScalaDuration
import scala.io.Source

final class CatalogueReplaySuite extends FunSuite:
  import CatalogueContributionSuite.{fixture, rows, Twin, World}

  override val munitTimeout: ScalaDuration = ScalaDuration(5, "min")

  private val codec = BundleEncoding.withManifests(ManifestEncoding())
  private val registry = Registry
    .from(Vector(LibraryProtocol.contribution, CatalogueProtocol.contribution, IdentityProtocol.contribution))
    .fold(problem => fail(problem.toString), identity)
  private def right[A](value: Either[Problems, A]): A = value.fold(problems => fail(problems.toString), identity)

  private def resource(name: String): String =
    val source = Source.fromResource(name)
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

  Twin.values.foreach { twin =>
    test(s"${twin.label}: native catalogue bundles reproduce all three original plan rounds"):
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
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
      fixture(twin, site, "m8_catalogue_replay", Some(creation)) { world =>
        fixture(twin, site, "m8_catalogue_plan_home", Some(creation)) { home =>
          val seed = PeriodsOperations.DatasetBody.lift.carried(Text.of(resource("periods/periodo-seed.json")))
          val periodSources = PeriodsSources(() => Right(seed), _ => fail("unexpected PeriodO download"), Vector.empty)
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
            val gazetteer = GazetteerControllers(world.gazetteer, files, jobs, runner, TestComposition.gazetteerLimits)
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
                  records.map(record => record -> EventMerge.Placement.New(record.eventId, EventMerge.Rationale.Fresh)),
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
          (1 to 43).filterNot(Set(20, 21, 22)).foreach(index => execute(index, home))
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
                        DataOracle.field(operation, field).asNumber.flatMap(_.toLong).getOrElse(fail(s"missing $field"))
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
          (547 to 561).foreach(index => diverge(index, world))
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
          (536 to 546).foreach(index => diverge(index, receiving))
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
        }
      }
  }

  private object Text extends Newtype[String, Pure]:
    def of(value: String): Text.T = carry(value)
    def raw(value: Bundle.Payload): String = unwrap(lift.carried(value))

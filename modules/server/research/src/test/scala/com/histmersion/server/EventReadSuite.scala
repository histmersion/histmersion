package com.histmersion
package server

import config.catalogue.EventsConfig
import config.settings.{LayeredSettings, Layers, ReferenceConf}
import domain.catalogue.events.{Event, EventService, GeometryCodec}
import domain.catalogue.evidence.Attestation
import domain.catalogue.places.{CatalogueState, Place, PlaceScopeService, PostgresPlaceScopeRepository}
import domain.kernel.creator.Creator
import domain.kernel.database.Transactor
import domain.kernel.time.Year
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import util.database.SharedState
import util.database.{Instance, TestDatabase}
import util.database.Sql.written
import util.http.Http
import util.identity.Ids
import util.runtime.{Graph, Scope}
import util.settings.{Access, Page, SettingsFile}

import com.augustnagro.magnum.sql
import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.optics.syntax.*
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend}
import sttp.model.Uri
import sttp.tapir.{Codec, CodecFormat, DecodeResult}
import sttp.tapir.server.netty.sync.NettySyncServer

import java.util.Random

final class EventReadSuite extends FunSuite:
  private enum Twin:
    case InMemory, Postgres

  private def dated: Event = Event(
    id = Event.Id("review_eruption"),
    label = Event.Label("Review eruption"),
    kind = Event.Kind("eruption"),
    timeSpan = Event.TimeSpan(notBefore = Some(Year(-1624L)), notAfter = Some(Year(-1596L))),
    historicity = Event.Historicity.Attested,
    placeId = None,
    parentId = None,
    description = None,
    citekey = None,
    scale = Event.Scale.Local,
    scaleStated = Event.ScaleStated.Stated,
    tier = Event.Tier.Catalogue,
    precision = Event.Precision.Precise,
    central = Some(Event.Central(-1610L)),
    plusMinus = Some(Event.PlusMinus(14L)),
    datingMethod = Some(Event.DatingMethod("Isotopic: 14C (calibrated)")),
    names = Vector.empty,
    catalogue = None,
    wikidata = None,
    geometry = Some(Event.Geometry("""{"type":"Point","coordinates":[25.4,36.4]}""")),
    creator = Some(
      Creator.Automated(
        Creator.Part.Unrecorded,
        Creator.Part.Unrecorded,
        Creator.Part.Known(Creator.Agent.Code),
        Creator.Part.Unrecorded
      )
    ),
    createdAt = None
  )

  private def records: Vector[Event] =
    val war = dated
      .modify(_.id)
      .setTo(Event.Id("review_war"))
      .modify(_.label)
      .setTo(Event.Label("The Zzmarch war"))
      .modify(_.kind)
      .setTo(Event.Kind("war"))
      .modify(_.timeSpan)
      .setTo(Event.TimeSpan(notBefore = Some(Year(-1320L)), notAfter = Some(Year(-1280L))))
      .modify(_.central)
      .setTo(None)
      .modify(_.plusMinus)
      .setTo(None)
      .modify(_.datingMethod)
      .setTo(None)
      .modify(_.scale)
      .setTo(Event.Scale.Regional)
      .modify(_.geometry)
      .setTo(
        Some(
          Event
            .Geometry("""{"type":"Polygon","coordinates":[[[25,36],[25.5,36.001],[26,36],[26,37],[25,37],[25,36]]]}""")
        )
      )
    val fire = war
      .modify(_.id)
      .setTo(Event.Id("review_fire"))
      .modify(_.label)
      .setTo(Event.Label("Review burns"))
      .modify(_.tier)
      .setTo(Event.Tier.Attested)
      .modify(_.geometry)
      .setTo(None)
    val undated = war
      .modify(_.id)
      .setTo(Event.Id("review_undated"))
      .modify(_.label)
      .setTo(Event.Label("Undated review"))
      .modify(_.timeSpan)
      .setTo(Event.TimeSpan())
      .modify(_.precision)
      .setTo(Event.Precision.Undated)
      .modify(_.geometry)
      .setTo(None)
    val approximate = war
      .modify(_.id)
      .setTo(Event.Id("review_approximate"))
      .modify(_.label)
      .setTo(Event.Label("Approximate review"))
      .modify(_.timeSpan)
      .setTo(Event.TimeSpan(notBefore = Some(Year(-1800L)), notAfter = Some(Year(-1200L))))
      .modify(_.precision)
      .setTo(Event.Precision.Approximate)
      .modify(_.geometry)
      .setTo(None)
    val imprecise = approximate
      .modify(_.id)
      .setTo(Event.Id("review_imprecise"))
      .modify(_.label)
      .setTo(Event.Label("Imprecise review"))
      .modify(_.timeSpan)
      .setTo(Event.TimeSpan(notBefore = Some(Year(-3000L)), notAfter = Some(Year(-1000L))))
      .modify(_.precision)
      .setTo(Event.Precision.Imprecise)
    Vector(dated, war, fire, undated, approximate, imprecise)

  private def state: CatalogueState = CatalogueState(
    events = records.map(e => e.id -> e).toMap,
    attestations = Vector(
      Attestation(
        id = Attestation.Id(30L),
        citekey = Event.Citekey("review_z"),
        targetType = Attestation.TargetType.Event,
        targetId = Attestation.TargetId("review_fire"),
        quote = Some(Attestation.Quote("Later quote"))
      ),
      Attestation(
        id = Attestation.Id(20L),
        citekey = Event.Citekey("review_z"),
        targetType = Attestation.TargetType.Event,
        targetId = Attestation.TargetId("review_fire"),
        quote = Some(Attestation.Quote("First quote"))
      ),
      Attestation(
        id = Attestation.Id(40L),
        citekey = Event.Citekey("review_a"),
        targetType = Attestation.TargetType.Event,
        targetId = Attestation.TargetId("review_fire"),
        quote = Some(Attestation.Quote("Other source"))
      )
    ),
    eventFindings = Vector(
      Event.FindingRef.Located(
        Event.FindingRef.Id("review_finding"),
        Event.Citekey("review_a"),
        Event.FindingRef.Claim("Nearby review finding"),
        Some(Place.Point(lat = Place.Lat(36.4), lon = Place.Lon(25.5))),
        Place.Period(start = Some(Year(-1610L)), end = Some(Year(-1600L)))
      ),
      Event.FindingRef.Located(
        Event.FindingRef.Id("review_late"),
        Event.Citekey("review_a"),
        Event.FindingRef.Claim("Later review finding"),
        Some(Place.Point(lat = Place.Lat(36.4), lon = Place.Lon(25.4))),
        Place.Period(start = Some(Year(-1500L)), end = Some(Year(-1490L)))
      )
    ),
    corrections = Vector(
      correction(
        Event.Correction.Id(1L),
        Event.Correction.Status.Active,
        Event.Correction.Value.Historicity(Event.Historicity("kept")),
        Event.Correction.Value.Historicity(Event.Historicity("original"))
      ),
      correction(
        Event.Correction.Id(2L),
        Event.Correction.Status.Agreed,
        Event.Correction.Value.Label(Event.Label("kept")),
        Event.Correction.Value.Label(Event.Label("original"))
      ),
      correction(
        Event.Correction.Id(3L),
        Event.Correction.Status.Conflict,
        Event.Correction.Value.Description(Some(Event.Description("kept"))),
        Event.Correction.Value.Description(None)
      )
    )
  )

  private def correction(
      id: Event.Correction.Id,
      status: Event.Correction.Status,
      value: Event.Correction.Value,
      upstreamValue: Event.Correction.Value
  ): Event.Correction =
    Event.Correction(
      id = id,
      targetKind = Event.Correction.TargetKind("event"),
      targetId = Event.Correction.TargetId("review_eruption"),
      value = value,
      upstream = None,
      upstreamValue = upstreamValue,
      upstreamNow = None,
      status = status,
      label = Some(Event.Correction.Label("Review eruption")),
      createdAt = Event.Correction.CreatedAt("2026-01-01T00:00:00Z"),
      checkedAt = None
    )

  private def memory(settings: EventsConfig): EventService = EventService.InMemory(
    SharedState(state),
    GeometryCodec(),
    EventService.Proximity(
      EventService.Tolerance.Km.lift.carried(settings.links.km),
      EventService.Tolerance.Years.lift.carried(settings.links.years),
      EventService.Limit.lift.carried(settings.links.nearFindings),
      EventService.Tolerance.Km.lift.carried(settings.leads.km),
      EventService.Tolerance.Years.lift.carried(settings.leads.years)
    ),
    TestResearchDefaults.clock,
    Ids(TestResearchDefaults.clock, Random(71)),
    EventComponents.catalogueInfos(settings),
    sources = query =>
      if query.filter.tags.isEmpty && query.filter.q.isEmpty && query.filter.places.isEmpty then None
      else
        Some(if query.filter.tags.forall(_.shown.equalsIgnoreCase("oracle")) then
          Vector(Event.Citekey("review_a"), Event.Citekey("review_z"))
        else Vector.empty)
    ,
    source = _ => Some((Some(Event.SourceRef.Title("Review source")), None))
  )

  private def seed(transactor: Transactor): Unit =
    val inserted = transactor.write {
      records.foreach { event =>
        val geometry = if event.id == Event.Id("review_eruption") then Some("POINT (25.4 36.4)")
        else if event.id == Event.Id("review_war") then Some("POLYGON ((25 36,25.5 36.001,26 36,26 37,25 37,25 36))")
        else None
        val _ =
          sql"""INSERT INTO events (id, label, kind, not_before, not_after, historicity, scale, central, plus_minus, dating_method, geom, creator, created_at)
          VALUES (${event.id}, ${event.label}, ${event.kind}, ${event.timeSpan.notBefore}, ${event.timeSpan.notAfter},
            ${event.historicity}, ${event.scale}, ${event.central}, ${event.plusMinus}, ${event.datingMethod}, ST_GeomFromText($geometry, 4326),
            '{"kind":"automated","agent":{"kind":"code"}}', NULL)""".update.written
      }
      val _ = sql"""INSERT INTO sources (citekey, title, tags, creator) VALUES
        ('review_a', 'Review source', '{oracle}', '{"kind":"unattributed","surface":"rest"}'),
        ('review_z', 'Review source', '{oracle}', '{"kind":"unattributed","surface":"rest"}')""".update.written
      val _ =
        sql"""INSERT INTO attestations (id, citekey, target_type, target_id, quote, creator) OVERRIDING SYSTEM VALUE VALUES
        (30, 'review_z', 'event', 'review_fire', 'Later quote', '{"kind":"unattributed","surface":"rest"}'),
        (20, 'review_z', 'event', 'review_fire', 'First quote', '{"kind":"unattributed","surface":"rest"}'),
        (40, 'review_a', 'event', 'review_fire', 'Other source', '{"kind":"unattributed","surface":"rest"}')""".update.written
      val _ = sql"""INSERT INTO findings (id, citekey, claim, geom, period, creator) VALUES
        ('review_finding', 'review_a', 'Nearby review finding', ST_GeomFromText('POINT (25.5 36.4)', 4326), int8range(-1610, -1600, '[]'), '{"kind":"unattributed","surface":"rest"}'),
        ('review_late', 'review_a', 'Later review finding', ST_GeomFromText('POINT (25.4 36.4)', 4326), int8range(-1500, -1490, '[]'), '{"kind":"unattributed","surface":"rest"}')""".update.written
      val _ = sql"""INSERT INTO corrections (id, target_kind, target_id, field, value, upstream_value, status, creator) VALUES
        (1, 'event', 'review_eruption', 'historicity', '"kept"', '"original"', 'active', '{"kind":"unattributed","surface":"rest"}'),
        (2, 'event', 'review_eruption', 'label', '"kept"', '"original"', 'agreed', '{"kind":"unattributed","surface":"rest"}'),
        (3, 'event', 'review_eruption', 'description', '"kept"', 'null', 'conflict', '{"kind":"unattributed","surface":"rest"}')""".update.written
      Right(())
    }
    assertEquals(inserted, Right(()))

  private def withFixture(twin: Twin)(use: (EventsConfig -> EventService, PlaceScopeService) => Unit): Unit = twin match
    case Twin.InMemory => use(memory, PlaceScopeService.InMemory(SharedState(state)))
    case Twin.Postgres =>
      TestDatabase.scratch("event_read_regressions") { settings =>
        TestDatabase.opened(settings, Instance.Holder("event-read-suite")) { database =>
          val _ = database.migrate().getOrElse(fail("migration"))
          seed(database.transactor)
          use(
            EventComponents.postgres(
              database.transactor,
              TestResearchDefaults.clock,
              LibraryEventSources.postgres(database.transactor)
            ),
            PlaceScopeService(database.transactor, PostgresPlaceScopeRepository())
          )
        }
      }

  private def field(json: Json, name: String): Json = json.asObject.flatMap(_(name)).getOrElse(fail(s"missing $name"))
  private def array(json: Json): Vector[Json] = json.asArray.getOrElse(fail("array"))
  private def text(json: Json): String = json.asString.getOrElse(fail("text"))
  private def ids(json: Json, member: String, key: String): Vector[String] =
    array(field(json, member)).map(row => text(field(row, key)))

  Twin.values.foreach { twin =>
    val name = twin match
      case Twin.InMemory => "In memory"
      case Twin.Postgres => "PostgreSQL"
    test(s"$name: event HTTP answers and Markdown follow normalized queries and settings reloads") {
      withFixture(twin) { (factory, _) =>
        Scope.supervised {
          val reference = TestResearchDefaults.bundled
          val layers = Layers.of(reference, Layers.UserFile.none, Map.empty).getOrElse(fail("layers"))
          val written = SharedState(Option.empty[Page.File.Text])
          val settings = LayeredSettings(layers, ReferenceConf.of(reference).catalogue, SettingsFile.InMemory(written))
          given Http = TestResearchDefaults.offline
          val graph = Graph[Layers, Http^{}](layers, TestResearchDefaults.clock)
          val events = EventComponents.live(graph, LibraryEventSources.paging)(factory).getOrElse(fail("events node"))
          val pageSize = PersonalComposition.listLimit(graph).getOrElse(fail("page node"))
          val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("network"))
          val composition = TestResearchComposition
            .Boot(
              reference,
              Vector(loopback),
              TestResearchDefaults.owner,
              plugins = TestUtilComposition.bundledPlugins,
              liveEvents = Some(events),
              livePageSize = Some(pageSize),
              runtimeGraph = Some(graph),
              runtimeSettings = Some(settings)
            )
            .composition
          val options = composition.options
          val served = composition.served.toList
          val server = NettySyncServer(options).host("127.0.0.1").port(0)
          val binding = summon[Scope].lending(server.addEndpoints(served).start())
          val backend = DefaultSyncBackend()
          def get(path: String): Json =
            val response =
              basicRequest.get(Uri.parse(s"http://127.0.0.1:${binding.port}$path").getOrElse(fail("uri"))).send(backend)
            val body = response.body.fold(identity, identity)
            assertEquals(response.code.code, 200, body)
            readFromString[Json](body)
          def tool(name: String, arguments: Json): String =
            val request = Json.obj(
              "jsonrpc" -> Json.fromString("2.0"),
              "id" -> Json.fromInt(1),
              "method" -> Json.fromString("tools/call"),
              "params" -> Json.obj("name" -> Json.fromString(name), "arguments" -> arguments)
            )
            val response = basicRequest
              .post(Uri.parse(s"http://127.0.0.1:${binding.port}/mcp").getOrElse(fail("uri")))
              .header("Content-Type", "application/json")
              .header("Accept", "application/json, text/event-stream")
              .body(writeToString(request))
              .send(backend)
            val body = response.body.fold(identity, identity)
            assertEquals(response.code.code, 200, body)
            val payload =
              body.linesIterator.find(_.startsWith("data:")).map(_.stripPrefix("data:").trim).getOrElse(body)
            text(
              field(
                array(field(field(readFromString[Json](payload), "result"), "content")).headOption
                  .getOrElse(fail("content")),
                "text"
              )
            )
          try
            assertEquals(ids(get("/api/events?title=Zzmarch"), member = "events", key = "id"), Vector("review_war"))
            assertEquals(
              ids(get("/api/events?title=burns&tag=oracle"), member = "events", key = "id"),
              Vector("review_fire")
            )
            assertEquals(ids(get("/api/events?title=Zzmarch&tag=oracle"), member = "events", key = "id"), Vector.empty)
            assertEquals(
              writeToString(get("/api/events?from=-1200&to=-1400")),
              writeToString(get("/api/events?from=-1400&to=-1200"))
            )
            assertEquals(
              ids(
                get("/api/events?tag=%20oracle%20,%20&historicity=&tier=&text=%20&placeId=%20"),
                member = "events",
                key = "id"
              ),
              Vector("review_fire")
            )
            val all = get("/api/events")
            assertEquals(
              ids(get("/api/events?offset=1&limit=2147483647"), member = "events", key = "id"),
              ids(all, member = "events", key = "id").drop(1)
            )
            assertEquals(
              ids(get("/api/events/leads?offset=1&limit=2147483647"), member = "leads", key = "eventId"),
              ids(get("/api/events/leads"), member = "leads", key = "eventId").drop(1)
            )
            assert(
              ids(get("/api/events?from=-1700&to=-1200"), member = "events", key = "id").contains("review_undated")
            )
            assert(
              ids(get("/api/events/leads?from=-1700&to=-1200"), member = "leads", key = "eventId").contains(
                "review_undated"
              )
            )
            val entry = get("/api/events/review_eruption")
            assertEquals(text(field(field(field(entry, "creator"), "agent"), "kind")), "code")
            val markdown = tool("event", Json.obj("id" -> Json.fromString("review_eruption")))
            assert(markdown.contains("_Created by code_"), markdown)
            assert(!markdown.contains("at ?"), markdown)
            assertEquals(ids(entry, member = "corrections", key = "status"), Vector("conflict", "active", "agreed"))
            assertEquals(array(field(entry, "findings")).size, 2)
            val sources = array(field(get("/api/events/review_fire"), "sources"))
            assertEquals(sources.map(row => text(field(row, "citekey"))), Vector("review_a", "review_z"))
            assertEquals(sources.map(row => text(field(row, "quote"))), Vector("Other source", "First quote"))
            assert(
              tool("event", Json.obj("id" -> Json.fromString("review_eruption")))
                .contains("1610 BCE ± 14 (isotopic: 14C (calibrated))")
            )
            assert(
              tool("event", Json.obj("id" -> Json.fromString("review_imprecise")))
                .contains("imprecise date — listed, not drawn on the map at a year")
            )
            assert(tool("events", Json.obj()).contains("approximate date"))
            assert(tool("events", Json.obj()).contains("imprecise date"))
            val beforeOutline = array(field(get("/api/events/geo"), "events"))
              .find(row => text(field(row, "id")) == "review_war")
              .map(row => field(row, "outline"))
            val catalogues = array(get("/api/events/catalogues"))
            assert(catalogues.nonEmpty)
            val catalogueIds = catalogues.map(row => text(field(row, "id")))
            assert(Vector("gvp", "noaa", "wikidata").forall(catalogueIds.contains), catalogues.toString)
            assert(
              catalogues
                .filter(row => Vector("gvp", "noaa", "wikidata").contains(text(field(row, "id"))))
                .forall(row => field(row, "configured").asBoolean.contains(true)),
              catalogues.toString
            )
            def reloadConfig(changed: String): Unit =
              summon[Codec[String, Page.File.Text, CodecFormat.TextPlain]].decode(changed) match
                case DecodeResult.Value(value) => written.set(Some(value))
                case other                     => fail(other.toString)
              val reloaded = basicRequest
                .post(Uri.parse(s"http://127.0.0.1:${binding.port}/api/config/reload").getOrElse(fail("reload uri")))
                .send(backend)
              val reloadBody = reloaded.body.fold(identity, identity)
              assertEquals(reloaded.code.code, 200, reloadBody)
              val report = readFromString[Json](reloadBody)
              assertEquals(field(report, "published").asBoolean, Some(true), reloadBody)
              assert(array(field(report, "rebuilt")).map(text).contains("catalogue.events"), reloadBody)
            reloadConfig("histmersion.events.links.near-findings = 1")
            assertEquals(array(field(get("/api/events/review_eruption"), "findings")).size, 1)
            reloadConfig("histmersion.limits.search = 2")
            assertEquals(array(field(get("/api/events"), "events")).size, 2)
            assertEquals(array(field(get("/api/events/leads"), "leads")).size, 2)
            assertEquals(array(field(get("/api/events/corrections"), "corrections")).size, 2)
            assertEquals(array(field(get("/api/events?limit=2147483647"), "events")).size, 6)
            assert(tool("events", Json.obj()).contains("_showing 1–2 of 6 — next: offset=2 — full set: limit=6_"))
            assert(
              tool("events", Json.obj("offset" -> Json.fromInt(7))).contains("_offset=7 is past the end: there are 6_")
            )
            val changed = """histmersion {
              events { links { km = 1, years = 0, near-findings = 1 }, leads { km = 1, years = 0 }, catalogues = [], corrections-limit = 1, full-set-max = 1 }
              ui.events { map-limit = 1, outline-tolerance-deg = 1 }
              limits { search = 1, max-page = 2 }
              personal.list-limit = 3
            }"""
            reloadConfig(changed)
            assertEquals(array(field(get("/api/events/review_eruption"), "findings")).size, 0)
            val lead = array(field(get("/api/events/leads?title=Review%20eruption&limit=10"), "leads")).headOption
              .getOrElse(fail("eruption lead"))
            assertEquals(writeToString(field(lead, "findingsNear")), "0")
            val reloadedCatalogues = array(get("/api/events/catalogues"))
            val reloadedIds = reloadedCatalogues.map(row => text(field(row, "id")))
            assert(reloadedIds.nonEmpty, "an installed catalogue the settings no longer name is still listed")
            assert(reloadedIds.forall(catalogueIds.contains), reloadedCatalogues.toString)
            assert(
              reloadedCatalogues.forall(row => field(row, "configured").asBoolean.contains(false)),
              reloadedCatalogues.toString
            )
            assertEquals(array(field(get("/api/events"), "events")).size, 1)
            assertEquals(array(field(get("/api/events?limit=2147483647"), "events")).size, 2)
            assertEquals(array(field(get("/api/events/leads?limit=2147483647"), "leads")).size, 2)
            assertEquals(array(field(get("/api/events/corrections"), "corrections")).size, 1)
            assertEquals(array(field(get("/api/events/corrections?limit=2147483647"), "corrections")).size, 2)
            assert(!tool("events", Json.obj()).contains("full set:"))
            assertEquals(array(field(get("/api/events/geo"), "events")).size, 1)
            val afterOutline =
              array(field(get("/api/events/geo?title=Zzmarch"), "events")).headOption.map(row => field(row, "outline"))
            assert(beforeOutline.map(writeToString(_)) != afterOutline.map(writeToString(_)))
          finally
            backend.close()
            graph.close()
        }
      }
    }
  }

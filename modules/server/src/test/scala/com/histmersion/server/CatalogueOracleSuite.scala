package com.histmersion
package server

import api.catalogue.periods.PeriodsOperations
import config.plugins.PluginHostConfig
import config.settings.Layers
import domain.catalogue.events.EventReadService
import domain.catalogue.events.TileRead
import domain.catalogue.events.{
  EventImportService,
  EventService,
  GeometryCodec,
  PostgresEventImportRepository,
  PostgresEventRepository,
  PostgresEventSourceReferences
}
import domain.catalogue.evidence.{
  AttestationService,
  EventLinkService,
  PostgresAttestationRepository,
  PostgresAttestationSourceReferences,
  PostgresEventLinkRepository
}
import domain.catalogue.gazetteer.{
  Gazetteer,
  GazetteerService,
  Geocode,
  PostgresGazetteerRepository,
  StorageGazetteerFiles
}
import domain.catalogue.maptiles.{MapTileService, MvtWriter, TileRepo}
import domain.catalogue.periods.{HistoricalPeriod, PeriodService, PeriodsSources, PostgresPeriodRepository}
import domain.catalogue.places.{
  Place,
  PlaceScopeService,
  PlaceService,
  PostgresPlaceRepository,
  PostgresPlaceScopeRepository
}
import domain.kernel.entity.IdSource
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.time.Year
import domain.library.search.{PostgresEventSourceFilter, PostgresSearchRepository, SearchService}
import domain.library.sources.Source as LibrarySource
import domain.library.sources.{
  ArticleMentions,
  AttestationSourceReferrer,
  Body,
  EventSourceReferrer,
  PostgresPassageSource,
  PostgresSourceRepository,
  SourceService
}
import domain.media.assets.{MapRepo, MediaMapLayer, PictureMapProjection}
import kernel.Newtype
import kernel.boundary.config.NewtypeConfig.given
import kernel.boundary.text.Show.shown
import operations.grant.Grant
import util.database.{Database, DatabaseSettings, Instance, TestDatabase}
import util.http.{Http, Response, Status}
import util.identity.Ids
import util.nonempty.NonEmptyVector
import util.plugins.{Grants, PluginSet, ProviderCalled}
import util.plugins.guard.Guarded
import util.runtime.{Live, Scope}
import util.settings.Access
import util.storage.{Content, Files, Key, Location, Root}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite
import org.ekrich.config.ConfigValueFactory
import sttp.client4.{asByteArrayAlways, basicRequest, DefaultSyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.server.netty.sync.NettySyncServer

import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest
import java.sql.{Connection, DriverManager}
import java.time.Duration
import java.util.{HexFormat, Random}

import scala.annotation.tailrec
import scala.io.Source

final class CatalogueOracleSuite extends FunSuite:
  private val reference = "histmersion { server { port = 8000 } }"

  private type Raw = Raw.T
  private object Raw extends Newtype[String, Pure]:
    def of(raw: String): Raw = carry(raw)

  private def loopback: Access.Network = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))

  private def canonical(json: Json): String =
    json.asObject match
      case Some(obj) =>
        obj.fields.sortBy(_._1).map((key, value) => s""""$key":${canonical(value)}""").mkString("{", ",", "}")
      case None =>
        json.asArray match
          case Some(arr) => arr.map(canonical).mkString("[", ",", "]")
          case None      => writeToString(json)(using JsonCodec.jsonValueCodec)

  private def parsed(text: String): Json = readFromString(text)(using JsonCodec.jsonValueCodec)

  private val TimeRe =
    "\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}:\\d{2}(?:\\.\\d+)?(?:Z|[+-]\\d{2}(?::?\\d{2})?)?".r

  private def normalised(value: Json): Json =
    value.asString match
      case Some(text) =>
        if TimeRe.pattern.matcher(text).matches() then Json.fromString("TS")
        else if UuidRe.pattern.matcher(text).matches() then Json.fromString("UUID")
        else value
      case None =>
        value.asArray match
          case Some(arr) => Json.fromValues(arr.map(normalised))
          case None      =>
            value.asObject match
              case Some(obj) =>
                Json.fromJsonObject(JsonObject(obj.fields.map { (key, inner) =>
                  key -> (if key == "km" && inner.isNumber then kilometres(inner) else normalised(inner))
                }))
              case None => value

  private val KmScale = 6

  private def kilometres(value: Json): Json =
    value.asNumber
      .flatMap(_.toBigDecimal)
      .filter(_.scale > KmScale)
      .fold(value)(d => Json.fromBigDecimal(d.setScale(KmScale, BigDecimal.RoundingMode.HALF_UP)))

  private def normalisedText(text: String): String =
    UuidRe.replaceAllIn(TimeRe.replaceAllIn(text, "TS"), "UUID")

  private val UuidRe =
    "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}".r

  private def polygon(lon0: Double, lat0: Double, lon1: Double, lat1: Double): String =
    s"""{"type":"Polygon","coordinates":[[[$lon0,$lat0],[$lon1,$lat0],[$lon1,$lat1],[$lon0,$lat1],[$lon0,$lat0]]]}"""

  private val SeedRegions =
    s"""{"type":"FeatureCollection","features":[
       |{"@id":"zzs_shore","type":"Feature","properties":{"title":"Zzshore"},
       | "names":[{"toponym":"Zzshore","lang":"en"},{"toponym":"Zzk\u00fcste","lang":"de"}],
       | "geometry":${polygon(lon0 = 30, lat0 = 36, lon1 = 40, lat1 = 42)}},
       |{"@id":"zzs_vale","type":"Feature","properties":{"title":"Zzvale"},
       | "when":{"timespans":[{"start":{"in":"-1800"},"end":{"in":"-1100"}}]},
       | "geometry":${polygon(lon0 = 33, lat0 = 38, lon1 = 36, lat1 = 41)},
       | "relations":[{"relationType":"gvp:broaderPartitive","relationTo":"zzs_shore"}]}
       |]}""".stripMargin

  private val SeedSites =
    """{"type":"FeatureCollection","features":[
      |{"@id":"zzs_tell","type":"Feature","properties":{"title":"Zztell"},
      | "when":{"timespans":[{"start":{"in":"-1700"},"end":{"in":"-1200"}}]},
      | "names":[{"toponym":"Zztell","lang":"en"},{"toponym":"Zzh\u00f6y\u00fck","lang":"tr"}],
      | "geometry":{"type":"Point","coordinates":[34.6,40.0]}},
      |{"@id":"zzs_ford","type":"Feature","properties":{"title":"Zzford"},
      | "geometry":{"type":"Point","coordinates":[35.1,39.4]}},
      |{"@id":"zzs_orphan","type":"Feature","properties":{"title":"Zzorphan"},
      | "geometry":{"type":"Point","coordinates":[34.0,39.0]},
      | "relations":[{"relationType":"gvp:broaderPartitive","relationTo":"zzs_nowhere"}]}
      |]}""".stripMargin

  private val ImportRegions =
    s"""{"type":"FeatureCollection","features":[
       |{"@id":"zz_land","type":"Feature","properties":{"title":"Zzland"},
       | "when":{"timespans":[{"start":{"in":"-2000"},"end":{"in":"-1000"}}]},
       | "names":[{"toponym":"Zzland","lang":"en"},{"toponym":"Zzlandia","lang":"la"}],
       | "geometry":${polygon(lon0 = 30, lat0 = 36, lon1 = 40, lat1 = 42)}},
       |{"@id":"zz_march","type":"Feature","properties":{"title":"Zzmarch"},
       | "when":{"timespans":[{"start":{"in":"-1600"},"end":{"in":"-1200"}}]},
       | "names":[{"toponym":"Zzmarch","lang":"en"}],
       | "geometry":${polygon(lon0 = 33, lat0 = 38, lon1 = 36, lat1 = 41)},
       | "relations":[{"relationType":"gvp:broaderPartitive","relationTo":"zz_land"}]},
       |{"@id":"zz_sea","type":"Feature","properties":{"title":"Zzsea"},
       | "geometry":${polygon(lon0 = 20, lat0 = 30, lon1 = 29, lat1 = 35)}}
       |]}""".stripMargin

  private val ImportSites =
    """{"type":"FeatureCollection","features":[
      |{"@id":"zz_hill","type":"Feature","properties":{"title":"Zzhill"},
      | "when":{"timespans":[{"start":{"in":"-1650"},"end":{"in":"-1180"}}]},
      | "names":[{"toponym":"Zzhill","lang":"en"},{"toponym":"Zzh\u00fcgel","lang":"de"}],
      | "geometry":{"type":"Point","coordinates":[34.6,40.0]}},
      |{"@id":"zz_port","type":"Feature","properties":{"title":"Zzport"},
      | "when":{"timespans":[{"start":{"in":"-1400"}}]},
      | "geometry":{"type":"Point","coordinates":[35.5,39.2]}},
      |{"@id":"zz_well","type":"Feature","properties":{"title":"Zzwell"},
      | "geometry":{"type":"Point","coordinates":[34.9,39.7]}},
      |{"@id":"zz_mound","type":"Feature","properties":{"title":"Zzmound"},
      | "when":{"timespans":[{"start":{"in":"-1500"},"end":{"in":"-1300"}}]},
      | "geometry":{"type":"Point","coordinates":[37.2,38.1]}},
      |{"@id":"zz_mound_dup","type":"Feature","properties":{"title":"Zzmound (again)"},
      | "geometry":{"type":"Point","coordinates":[37.21,38.11]}},
      |{"@id":"zz_lonely","type":"Feature","properties":{"title":"Zzlonely"},
      | "geometry":{"type":"Point","coordinates":[25.0,32.0]}}
      |]}""".stripMargin

  private val ManifestJson =
    """{"extracts":[
      |{"name":"geonames","file":"geonames-fixture.ndjson.gz","sha256":"20af2b1dd68f5bce2a5c9ea67bb06862038a7e007eb2d7872a4dfdb763954e5b","bytes":438,"features":2,"version":"fixture-1","title":"GeoNames fixture","licence":"CC BY 4.0","attribution":"GeoNames (geonames.org)"},
      |{"name":"tgn","file":"tgn-absent.ndjson.gz","sha256":"0000000000000000000000000000000000000000000000000000000000000000","bytes":1,"features":1,"version":"fixture-2","title":"TGN fixture","licence":"ODC-By 1.0"}
      |]}""".stripMargin

  private def rootOf(dir: String): Root =
    ConfigReader[Root]
      .from(ConfigValueFactory.fromAnyRef(dir))
      .getOrElse(fail(s"no root for $dir"))

  private def put(scratch: Files, relative: String, text: String): Unit =
    scratch
      .write(Key.lift.parsed(Raw.of(relative)).getOrElse(fail(s"bad key $relative")), Content.utf8(text))
      .getOrElse(fail(s"cannot write $relative"))

  private def putResource(scratch: Files, relative: String, resource: String): Unit =
    val in = getClass.getResourceAsStream(resource)
    try
      val content = Content.of(IArray.unsafeFromArray(in.readAllBytes()))
      scratch
        .write(Key.lift.parsed(Raw.of(relative)).getOrElse(fail(s"bad key $relative")), content)
        .getOrElse(fail(s"cannot write $relative"))
    finally in.close()

  private def gazText(text: String, tmp: String): String =
    val mounts = text
      .replace("GazetteerExtracts/", "TMP/gaz-extracts/")
      .replace("GazetteerDrop/", "TMP/gaz-lpf/")
      .replace("GazetteerFolder/", "TMP/gaz-init/")
      .replace("GazetteerSeed/", "TMP/gaz-init/places/")
      .replace(tmp, "TMP")
    UuidRe.replaceAllIn(TimeRe.replaceAllIn(mounts, "TS"), "UUID")

  private def gazNormalised(value: Json, tmp: String): Json =
    value.asString match
      case Some(text) => Json.fromString(gazText(text = text, tmp = tmp))
      case None       =>
        value.asArray match
          case Some(arr) => Json.fromValues(arr.map(gazNormalised(_, tmp = tmp)))
          case None      =>
            value.asObject match
              case Some(obj) =>
                Json.fromJsonObject(JsonObject(obj.fields.map((key, inner) => key -> gazNormalised(inner, tmp = tmp))))
              case None => value

  private def toolCall(tool: String, arguments: Json): String =
    val args = writeToString(arguments)(using JsonCodec.jsonValueCodec)
    s"""{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"$tool","arguments":$args}}"""

  private def toolAnswer(body: String): String =
    val payload = body.linesIterator.find(_.startsWith("data:")).map(_.stripPrefix("data:").trim).getOrElse(body)
    parsed(payload).asObject
      .flatMap(_("result"))
      .flatMap(_.asObject)
      .flatMap(_("content"))
      .flatMap(_.asArray)
      .flatMap(_.headOption)
      .flatMap(_.asObject)
      .flatMap(_("text"))
      .flatMap(_.asString)
      .getOrElse(fail(s"no tool text in $body"))

  private def withScratch[A](suite: String)(use: (DatabaseSettings, Database, Connection) => A): A =
    TestDatabase.scratch(suite) { settings =>
      TestDatabase.opened(settings, Instance.Holder("catalogue-oracle-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val connection = DriverManager.getConnection(settings.url.shown, settings.login.shown, "")
        try use(settings, database, connection)
        finally connection.close()
      }
    }

  test("numeric normalization rounds only the master's kilometre fields"):
    val actual = parsed(
      """{"km":1.123456789,"lat":2.123456789,"nested":{"magnitude":3.123456789,"km":4.123456789},"values":[5.123456789]}"""
    )
    val expected = parsed(
      """{"km":1.123457,"lat":2.123456789,"nested":{"magnitude":3.123456789,"km":4.123457},"values":[5.123456789]}"""
    )
    assertEquals(canonical(normalised(actual)), canonical(expected))

  test("the catalogue fixture loads into next's schema, and the plan names every step of the ten files"):
    withScratch("catalogue_oracle") { (_, _, connection) =>
      val statement = connection.createStatement()
      try
        val _ = statement.execute(CatalogueOracle.resource("fixture.sql"))
        Vector(
          "places",
          "place_names",
          "place_overrides",
          "place_relations",
          "place_footprints",
          "place_aliases",
          "sources",
          "findings",
          "finding_places",
          "periods",
          "events",
          "event_catalogue",
          "corrections",
          "attestations"
        ).foreach { table =>
          val rows = statement.executeQuery(s"SELECT count(*) FROM public.$table")
          val _ = rows.next()
          assert(rows.getLong(1) > 0, s"$table is empty after the fixture")
        }
      finally statement.close()
      assertEquals(CatalogueOracle.plan.map(_._1).toSet, CatalogueOracle.allSteps.toSet)
      assertEquals(CatalogueOracle.plan.map(_._1).size, CatalogueOracle.allSteps.size)
      assertEquals(
        CatalogueOracle.plan.count(_._2 == CatalogueOracle.Verdict.Same),
        CatalogueOracle.steps("periods").size + CatalogueOracle.steps("places").size +
          CatalogueOracle.steps("evidence").size + CatalogueOracle.steps("passages").size +
          CatalogueOracle
            .steps("map")
            .count(step => step.header.startsWith("GET ") || step.header.startsWith("tool ")) +
          CatalogueOracle.steps("gazetteer").count(step => CatalogueOracle.isGazetteerSame(step.header)) +
          CatalogueOracle.plan.count((step, verdict) =>
            (step.file == "events" || step.file == "written") && verdict == CatalogueOracle.Verdict.Same
          )
      )
    }

  test("every read-only line next serves replays over HTTP on the fixture: the periods and places reads and tools"):
    withScratch("catalogue_oracle_reads") { (_, database, connection) =>
      val statement = connection.createStatement()
      try
        val _ = statement.execute(CatalogueOracle.resource("fixture.sql"))
        val laterCandidate = statement.executeUpdate(
          "DELETE FROM event_link_candidates WHERE event_id = 'zz_war' AND citekey = 'zzhill1990_battle' AND status = 'proposed' AND score = 0.6"
        )
        val laterCheck = statement.executeUpdate("DELETE FROM event_link_checks WHERE event_id = 'zz_war'")
        assertEquals(laterCandidate, 1, "restore the event reads before the evidence link-list creates this candidate")
        assertEquals(laterCheck, 1, "a checked event is listed as stored, so the link-list must compute it again")
      finally statement.close()
      val periods =
        PeriodService(
          database.transactor,
          PostgresPeriodRepository(),
          PeriodService.Site(TestComposition.clock)
        )
      val places =
        PlaceService(
          database.transactor,
          PostgresPlaceRepository(GazetteerService.ToleranceKm(10.0)),
          PlaceService.Site(modernFrom = Year(1500L))
        )
      val sources = PeriodsSources(
        seedDocument = () => Left(NonEmptyVector.one(HistoricalPeriod.Problem.UnknownSource)),
        download = _ => Left(NonEmptyVector.one(HistoricalPeriod.Problem.UnknownSource)),
        collections = Vector.empty
      )
      val eventsConf = TestComposition.bundledEvents
      val eventRepository =
        PostgresEventRepository(
          catalogues = Composition.catalogueInfos(eventsConf),
          linksKm = EventService.Tolerance.Km.lift.carried(eventsConf.links.km),
          linksYears = EventService.Tolerance.Years.lift.carried(eventsConf.links.years),
          nearFindingsLimit = EventService.Limit.lift.carried(eventsConf.links.nearFindings),
          leadsKm = EventService.Tolerance.Km.lift.carried(eventsConf.leads.km),
          leadsYears = EventService.Tolerance.Years.lift.carried(eventsConf.leads.years)
        )
      val events = EventService(
        database.transactor,
        eventRepository,
        PostgresEventSourceFilter(),
        Composition.catalogueInfos(eventsConf),
        GeometryCodec(),
        TestComposition.clock
      )
      val placeScope = PlaceScopeService(database.transactor, PostgresPlaceScopeRepository())
      val passageSource = PostgresPassageSource(PostgresSourceRepository(), TestComposition.clock)
      val eventLinks = EventLinkService(
        transactor = database.transactor,
        repository = PostgresEventLinkRepository(EventReadService(database.transactor, eventRepository)),
        sources = passageSource,
        settings = Live.fixed(TestComposition.linkSettings),
        attestations = PostgresAttestationRepository(),
        filter = PostgresEventSourceFilter()
      )
      val eventJobs = TestComposition.eventJobs(
        EventImportService(
          transactor = database.transactor,
          repository = PostgresEventImportRepository(eventRepository),
          geometry = GeometryCodec(),
          clock = TestComposition.clock
        ),
        eventLinks
      )
      val postgresSources =
        SourceService(
          transactor = database.transactor,
          repository = PostgresSourceRepository(),
          site = SourceService.Site(
            clock = TestComposition.clock,
            passages = TestComposition.passages,
            fullText = Body.Length(60000),
            chunk = Body.Length(4000),
            mentions = ArticleMentions.none,
            ids = Ids(TestComposition.clock, Random(7)),
            origin = TestComposition.origin
          ),
          referrers = LibrarySource.Referrer.Registry(
            Vector(
              AttestationSourceReferrer(PostgresAttestationSourceReferences()),
              EventSourceReferrer(PostgresEventSourceReferences())
            )
          )
        )
      val composition =
        TestComposition(
          reference,
          Vector(loopback),
          TestComposition.owner,
          plugins = TestComposition.bundledPlugins,
          tileService = Some(
            MapTileService(
              database.transactor,
              TileRepo(
                TileRead(eventRepository),
                PostgresEventSourceFilter(),
                Some(MediaMapLayer(database.transactor, MapRepo(), PictureMapProjection()))
              ),
              MvtWriter(),
              Live.fixed(TestComposition.tileSettings)
            )
          )
        )
          .composition(
            places,
            TestComposition.placesLimits,
            periods,
            sources,
            TestComposition.gazetteer,
            TestComposition.gazetteerFiles,
            TestComposition.gazetteerLimits,
            TestComposition.gazetteerSettings,
            events = events,
            placeScope = placeScope,
            eventsLimits = TestComposition.eventsLimits,
            attestations = AttestationService(database.transactor, PostgresAttestationRepository(), passageSource),
            eventLinks = eventLinks,
            eventJobs = eventJobs,
            sourcesOverride = Some(postgresSources),
            searchOverride = Some(
              SearchService(
                transactor = database.transactor,
                repository = PostgresSearchRepository(),
                site = SearchService.Site(
                  places = placeScope,
                  snippet = TestComposition.searching.snippet.words
                )
              )
            )
          )
      val options = composition.options
      val served = composition.served.toList
      Scope.supervised {
        val server = NettySyncServer(options).host("127.0.0.1").port(0)
        val binding = summon[Scope].lending(server.addEndpoints(served).start())
        val backend = DefaultSyncBackend()
        def mcp(tool: String, arguments: Json): String =
          val answer = basicRequest
            .post(Uri.parse(s"http://127.0.0.1:${binding.port}/mcp").getOrElse(fail("bad /mcp")))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json, text/event-stream")
            .body(toolCall(tool, arguments))
            .send(backend)
          val actual = answer.body.fold(identity, identity)
          assertEquals(answer.code.code, 200, actual)
          normalisedText(toolAnswer(actual)).stripSuffix("\n")
        try
          CatalogueOracle.plan
            .collect {
              case (step, CatalogueOracle.Verdict.Same) if step.file != "written" && step.file != "gazetteer" => step
            }
            .foreach { step =>
              step.header match
                case s"GET $path" =>
                  val target =
                    Uri.parse(s"http://127.0.0.1:${binding.port}$path").getOrElse(fail(s"bad oracle path $path"))
                  val answer = basicRequest.get(target).send(backend)
                  val actual = answer.body.fold(identity, identity)
                  val expectedStatus = step.body.takeWhile(_ != ' ')
                  val expectedBody = step.body.drop(expectedStatus.length).trim
                  assertEquals(answer.code.code, expectedStatus.toInt, s"$path answered $actual")
                  if expectedStatus == "404" then
                    val error =
                      parsed(actual).asObject.getOrElse(fail(s"$path did not answer an error object: $actual"))
                    assertEquals(error("outcome").flatMap(_.asString), Some("NotFound"), actual)
                    val problems = error("problems").flatMap(_.asArray).toVector.flatten
                    assertEquals(problems.size, 1, actual)
                    val problem =
                      problems.head.asObject.getOrElse(fail(s"$path did not answer a problem object: $actual"))
                    val group = step.file match
                      case "places"   => "place"
                      case "events"   => "event"
                      case "evidence" => "attestation"
                      case "passages" => "source"
                      case _          => "period"
                    assertEquals(problem("group").flatMap(_.asString), Some(group), actual)
                    assertEquals(problem("case").flatMap(_.asString), Some("Missing"), actual)
                  else if expectedStatus == "400" then
                    val error =
                      parsed(actual).asObject.getOrElse(fail(s"$path did not answer an error object: $actual"))
                    assertEquals(error("outcome").flatMap(_.asString), Some("Usage"), actual)
                    val problems = error("problems").flatMap(_.asArray).toVector.flatten
                    assertEquals(problems.size, 1, actual)
                    val problem =
                      problems.head.asObject.getOrElse(fail(s"$path did not answer a problem object: $actual"))
                    val (group, problemCase) =
                      if step.file == "events" then ("event", "UnknownStatus")
                      else if step.file == "evidence" then ("attestation", "UnknownTarget")
                      else if step.file == "map" then ("library", "Malformed")
                      else ("place", "UnknownPick")
                    assertEquals(problem("group").flatMap(_.asString), Some(group), actual)
                    assertEquals(problem("case").flatMap(_.asString), Some(problemCase), actual)
                    if step.file == "map" then
                      assertEquals(
                        problem("text").flatMap(_.asString),
                        Some(
                          "the request names a value the library cannot hold: a citekey, a year, a coordinate, or a word outside " +
                            "its vocabulary (a status, sort, facet field, histogram axis or unit)"
                        ),
                        actual
                      )
                  else
                    assertEquals(
                      canonical(normalised(parsed(actual))),
                      canonical(normalised(CatalogueOracle.currentJobShape(parsed(expectedBody)))),
                      path
                    )
                case s"tool periods $args" =>
                  val obj = parsed(args).asObject.getOrElse(fail(s"tool arguments are not an object: $args"))
                  val (tool, arguments) =
                    obj("id") match
                      case Some(id) =>
                        ("period", Json.fromJsonObject(JsonObject(Vector("id" -> id))))
                      case None =>
                        (
                          "periods",
                          Json.fromJsonObject(JsonObject(obj.fields.map {
                            case ("query", value) => "q" -> value; case kv => kv
                          }))
                        )
                  assertEquals(mcp(tool, arguments), step.body.stripSuffix("\n"), s"tool $tool $args")
                case s"tool places $args" =>
                  val obj = parsed(args).asObject.getOrElse(fail(s"tool arguments are not an object: $args"))
                  val (tool, arguments) =
                    obj("id") match
                      case Some(id) =>
                        ("place", Json.fromJsonObject(JsonObject(Vector("id" -> id))))
                      case None =>
                        (
                          "places",
                          Json.fromJsonObject(JsonObject(obj.fields.map {
                            case ("query", value) => "q" -> value
                            case ("name", value)  => "q" -> value
                            case kv               => kv
                          }))
                        )
                  assertEquals(mcp(tool, arguments), step.body.stripSuffix("\n"), s"tool $tool $args")
                case s"tool place_names $args" =>
                  val obj = parsed(args).asObject.getOrElse(fail(s"tool arguments are not an object: $args"))
                  val arguments = Json.fromJsonObject(JsonObject(obj.fields.map {
                    case ("placeId", value) => "place" -> value
                    case kv                 => kv
                  }))
                  assertEquals(
                    mcp("place_names", arguments),
                    step.body.stripSuffix("\n"),
                    s"tool place_names $args"
                  )
                case s"tool events $args" =>
                  val obj = parsed(args).asObject.getOrElse(fail(s"tool arguments are not an object: $args"))
                  val (tool, arguments) =
                    obj("id") match
                      case Some(id) =>
                        ("event", Json.fromJsonObject(JsonObject(Vector("id" -> id))))
                      case None =>
                        (
                          "events",
                          Json.fromJsonObject(JsonObject(obj.fields.map {
                            case ("query", value) => "text" -> value
                            case kv               => kv
                          }))
                        )
                  assertEquals(mcp(tool, arguments), step.body.stripSuffix("\n"), s"tool $tool $args")
                case s"tool event_corrections $args" =>
                  val obj = parsed(args).asObject.getOrElse(fail(s"tool arguments are not an object: $args"))
                  val arguments = Json.fromJsonObject(JsonObject(obj.fields.toVector))
                  assertEquals(
                    mcp("event_corrections", arguments),
                    step.body.stripSuffix("\n"),
                    s"tool event_corrections $args"
                  )
                case s"tool attestations $args" =>
                  val arguments = Json.fromJsonObject(
                    JsonObject(parsed(args).asObject.getOrElse(fail(s"bad args: $args")).fields.toVector)
                  )
                  assertEquals(mcp("attestations", arguments), step.body.stripSuffix("\n"), s"tool attestations $args")
                case s"tool event_links $args" =>
                  val arguments = Json.fromJsonObject(
                    JsonObject(parsed(args).asObject.getOrElse(fail(s"bad args: $args")).fields.toVector)
                  )
                  assertEquals(mcp("event_links", arguments), step.body.stripSuffix("\n"), s"tool event_links $args")
                case s"tool passages $args" =>
                  val obj = parsed(args).asObject.getOrElse(fail(s"tool arguments are not an object: $args"))
                  val arguments = Json.fromJsonObject(JsonObject(obj.fields.map {
                    case ("query", value) => "q" -> value
                    case kv               => kv
                  }))
                  assertEquals(mcp("passages", arguments), step.body.stripSuffix("\n"), s"tool passages $args")
                case s"tool geo_when $args" =>
                  assertEquals(mcp("geo_when", parsed(args)), step.body.stripSuffix("\n"), s"tool geo_when $args")
                case s"tool histogram $args" =>
                  assertEquals(mcp("histogram", parsed(args)), step.body.stripSuffix("\n"), s"tool histogram $args")
                case other => fail(s"unknown same-planned block: $other")
            }
          val generation = connection.createStatement()
          try
            val _ = generation.execute(
              "DELETE FROM map_changes; INSERT INTO map_changes (grp, weight) VALUES ('places', 14), ('corpus', 9), ('events', 18), ('media', 1)"
            )
          finally generation.close()
          val tileLines = CatalogueOracle
            .steps("map")
            .find(_.header.startsWith("tiles:"))
            .getOrElse(fail("no tile capture"))
            .body
            .linesIterator
            .toVector
          val verdicts = tileLines.map { line =>
            val expected = line.split(" ")
            val path = expected(0)
            val target =
              Uri.parse(s"http://127.0.0.1:${binding.port}/api/tiles/$path").getOrElse(fail(s"bad tile path $path"))
            val response = basicRequest.get(target).response(asByteArrayAlways).send(backend)
            val bytes = response.body
            val sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
            val tag = response.header("etag").getOrElse("-")
            if response.code.code == 200 then
              val conditional = basicRequest
                .get(target)
                .header("If-None-Match", s"W/$tag")
                .response(asByteArrayAlways)
                .send(backend)
              assertEquals(conditional.code.code, 304, path)
              assertEquals(conditional.body.length, 0, path)
            val actual = s"$path ${response.code.code} ${bytes.length} $sha $tag"
            if expected(1) == "400" then
              assertEquals(response.code.code, 400, actual)
              val error = parsed(String(bytes, UTF_8)).asObject.getOrElse(fail(s"no tile error: $actual"))
              assertEquals(error("outcome").flatMap(_.asString), Some("Usage"), actual)
              val problems = error("problems").flatMap(_.asArray).toVector.flatten
              assertEquals(problems.size, 1, actual)
              val problem = problems.head.asObject.getOrElse(fail(s"no tile problem: $actual"))
              val expectedCase = if path.startsWith("nonsense/") then "UnknownLayer"
              else if path.startsWith("sites/40/") then "ZoomWithin"
              else "TileWithin"
              assertEquals(problem("group").flatMap(_.asString), Some("maptiles"), actual)
              assertEquals(problem("case").flatMap(_.asString), Some(expectedCase), actual)
              CatalogueOracle.Verdict.Intended("the refusal uses next's Usage/maptiles Error shape")
            else if actual == line then CatalogueOracle.Verdict.Same
            else
              assertEquals(response.code.code.toString, expected(1), actual)
              assertEquals(tag, expected(4), actual)
              val master = CapturedTileOrder
                .captured(bytes.toVector, expected(2).toInt, expected(3))
                .getOrElse(
                  fail(s"tile difference is not a captured feature permutation: expected $line; actual $actual")
                )
              CapturedTileOrder
                .verdict(next = bytes.toVector, master = master)
                .getOrElse(
                  fail(s"tile differs beyond the owner-approved order rule: expected $line; actual $actual")
                )
          }
          assertEquals(verdicts.count(_ == CatalogueOracle.Verdict.Same), 197)
          assertEquals(
            verdicts.count {
              case CatalogueOracle.Verdict.Intended(reason) => reason.startsWith("owner-approved 2026-12-12:")
              case CatalogueOracle.Verdict.Same | CatalogueOracle.Verdict.NotYet(_) |
                  CatalogueOracle.Verdict.Written(_) =>
                false
            },
            76
          )
        finally backend.close()
      }
    }

  test("the places' hand-curated writes replay over HTTP on the rewound fixture, answering as master recorded"):
    withScratch("catalogue_oracle_writes") { (_, database, connection) =>
      val statement = connection.createStatement()
      try
        val _ = statement.execute(CatalogueOracle.resource("fixture.sql"))
        val _ = statement.execute(CatalogueOracle.resource("rewind-writes.sql"))
        val _ = statement.execute("DELETE FROM findings")
      finally statement.close()
      val periods =
        PeriodService(
          database.transactor,
          PostgresPeriodRepository(),
          PeriodService.Site(TestComposition.clock)
        )
      val places =
        PlaceService(
          database.transactor,
          PostgresPlaceRepository(GazetteerService.ToleranceKm(10.0)),
          PlaceService.Site(modernFrom = Year(1500L))
        )
      val sources = PeriodsSources(
        seedDocument = () => Left(NonEmptyVector.one(HistoricalPeriod.Problem.UnknownSource)),
        download = _ => Left(NonEmptyVector.one(HistoricalPeriod.Problem.UnknownSource)),
        collections = Vector.empty
      )
      val requests: Map[String, (String, String)] = Map(
        "places import regions" -> ("/api/places/import?kind=region", ImportRegions),
        "places import sites" -> ("/api/places/import?kind=site", ImportSites),
        "places build-hierarchy" -> ("/api/places/build-hierarchy", ""),
        "places rebuild" -> ("/api/places/rebuild", ""),
        "places add" -> (
          "/api/places",
          """{"label":"Zzcamp","kind":"site","lon":36.4,"lat":39.9,"source":"a survey map","id":"zz_camp","names":["Zzlager"],"lang":"de","periodStart":-1350,"periodEnd":-1250}"""
        ),
        "places add, refused" -> ("/api/places", """{"label":"","kind":"site","lon":1,"lat":2,"source":"x"}"""),
        "places name add" -> ("/api/places/zz_hill/names", """{"name":"Zzhill Höyük","lang":"tr"}"""),
        "places name add 2" -> ("/api/places/zz_port/names", """{"name":"Old Zzport"}"""),
        "places name remove" -> ("/api/places/zz_port/names/remove", """{"name":"Old Zzport"}"""),
        "places name remove, imported" -> ("/api/places/zz_hill/names/remove", """{"name":"Zzhügel","lang":"de"}"""),
        "places override kind and period" -> (
          "/api/places/zz_well/override",
          """{"kind":"site","periodStart":-1500,"periodEnd":-1100,"reason":"the excavation report dates the well"}"""
        ),
        "places override point" -> (
          "/api/places/zz_port/override",
          """{"pointLat":39.25,"pointLon":35.55,"reason":"the harbour survey"}"""
        ),
        "places merge" -> (
          "/api/places/zz_mound_dup/merge",
          """{"into":"zz_mound","reason":"one tell, two records"}"""
        ),
        "places remove" -> ("/api/places/zz_lonely/remove", """{"reason":"a phantom"}"""),
        "places rename" -> ("/api/places/zz_camp/rename", """{"to":"zz_camp_north"}"""),
        "attestation place" -> (
          "/api/attestations",
          """{"citekey":"zzhill1990_battle","targetType":"place","targetId":"zz_hill","quote":"The battle of Zzhill","charStart":30,"charEnd":50}"""
        ),
        "attestation event" -> (
          "/api/attestations",
          """{"citekey":"zzhill1990_battle","targetType":"event","targetId":"zz_battle","quote":"fought below the walls","page":"12"}"""
        ),
        "attestation renamed place" -> (
          "/api/attestations",
          """{"citekey":"zzvolc2004_ash","targetType":"place","targetId":"zz_camp","quote":"Zzport","note":"by its old id"}"""
        ),
        "attestation refused" -> (
          "/api/attestations",
          """{"citekey":"zzhill1990_battle","targetType":"planet","targetId":"x"}"""
        ),
        "attestation missing source" -> (
          "/api/attestations",
          """{"citekey":"zznone1900_x","targetType":"place","targetId":"zz_hill"}"""
        ),
        "attestation patch" -> ("", """{"note":"patched"}"""),
        "event battle" -> (
          "/api/events/zz_battle",
          """{"label":"Battle of Zzhill","kind":"battle","timeSpan":{"notBefore":-1310,"notAfter":-1290},"placeId":"zz_hill","citekey":"zzhill1990_battle","description":"fought below the walls","datings":[{"eventId":"zz_battle","citekey":"zzhill1990_battle","timeSpan":{"notBefore":-1310,"notAfter":-1290},"method":"historical"}],"participants":[{"eventId":"zz_battle","actor":"the Zzport fleet","role":"ally"}]}"""
        ),
        "event fire" -> (
          "/api/events/zz_fire",
          """{"label":"Zzhill burns","kind":"destruction","timeSpan":{"notBefore":-1290,"notAfter":-1270},"placeId":"zz_hill","edges":[{"srcId":"zz_fire","dstId":"zz_battle","kind":"after","citekey":"zzhill1990_battle"}],"parentId":"zz_battle"}"""
        ),
        "event war" -> (
          "/api/events/zz_war",
          """{"label":"The Zzmarch war","kind":"war","timeSpan":{"notBefore":-1320,"notAfter":-1280},"geometry":"{\"type\":\"Polygon\",\"coordinates\":[[[33.5,38.5],[35.8,38.5],[35.8,40.5],[33.5,40.5],[33.5,38.5]]]}"}"""
        ),
        "event ash" -> (
          "/api/events/zz_ash",
          """{"label":"Ash over Zzport","kind":"eruption","timeSpan":{"notBefore":-1620,"notAfter":-1600},"placeId":"zz_port"}"""
        ),
        "event gone" -> (
          "/api/events/zz_gone",
          """{"label":"A deleted event","kind":"event","timeSpan":{"notBefore":-900,"notAfter":-800}}"""
        ),
        "event refused" -> ("/api/events/zz_bad", """{"label":"bad","scale":"huge"}"""),
        "event patch" -> (
          "/api/events/zz_war",
          """{"description":"a war of the march lords","scale":"regional"}"""
        ),
        "event rename" -> ("/api/events/zz_ash/rename", """{"to":"zz_ashfall"}"""),
        "event delete" -> ("/api/events/zz_gone", ""),
        "events import gvp" -> (
          "/api/events/import",
          """{"provider":"gvp","from":-2000,"to":-1000,"dryRun":false,"refresh":false}"""
        ),
        "event patch imported" -> (
          "/api/events/gvp_13879",
          """{"label":"An eruption, named by a person","description":"edited"}"""
        ),
        "event links recompute" -> ("/api/events/zz_battle/links", """{"recompute":true}"""),
        "event links confirm" -> ("/api/events/zz_battle/links", """{"confirm":["zzhill1990_battle"]}"""),
        "event links ash recompute" -> ("/api/events/zz_ashfall/links", """{"recompute":true}""")
      )
      val methods: Map[String, Method] = Map(
        "event battle" -> Method.PUT,
        "event fire" -> Method.PUT,
        "event war" -> Method.PUT,
        "event ash" -> Method.PUT,
        "event gone" -> Method.PUT,
        "event refused" -> Method.PUT,
        "event patch" -> Method.PATCH,
        "event patch imported" -> Method.PATCH,
        "event delete" -> Method.DELETE
      )
      val refusedCases: Map[String, String] =
        Map("places add, refused" -> "MissingField", "places name remove, imported" -> "NameByHand")
      val eventRefusedCases: Map[String, String] = Map("event refused" -> "UnknownScale")
      Scope.supervised {
        val gazetteer =
          GazetteerService(
            database.transactor,
            PostgresGazetteerRepository(),
            GazetteerService.Site(
              placeholderMin = Geocode.PlaceholderMin(4),
              openStartWindowYears = Gazetteer.WindowYears(300),
              pointAreaKinds = Gazetteer.DefaultPointAreaKinds.toSet,
              batch = GazetteerService.BatchSize(1000)
            )
          )
        val passageSource = PostgresPassageSource(PostgresSourceRepository(), TestComposition.clock)
        val eventsConf = TestComposition.bundledEvents
        val eventRepository =
          PostgresEventRepository(
            catalogues = Composition.catalogueInfos(eventsConf),
            linksKm = EventService.Tolerance.Km.lift.carried(eventsConf.links.km),
            linksYears = EventService.Tolerance.Years.lift.carried(eventsConf.links.years),
            nearFindingsLimit = EventService.Limit.lift.carried(eventsConf.links.nearFindings),
            leadsKm = EventService.Tolerance.Km.lift.carried(eventsConf.leads.km),
            leadsYears = EventService.Tolerance.Years.lift.carried(eventsConf.leads.years)
          )
        val events = EventService(
          database.transactor,
          eventRepository,
          PostgresEventSourceFilter(),
          Composition.catalogueInfos(eventsConf),
          GeometryCodec(),
          TestComposition.clock
        )
        val placeScope = PlaceScopeService(database.transactor, PostgresPlaceScopeRepository())
        val eventLinks = EventLinkService(
          transactor = database.transactor,
          repository = PostgresEventLinkRepository(EventReadService(database.transactor, eventRepository)),
          sources = passageSource,
          settings = Live.fixed(TestComposition.linkSettings),
          attestations = PostgresAttestationRepository(),
          filter = PostgresEventSourceFilter()
        )
        val outbound = Http.scripted(request =>
          val url = request.url.shown
          assert(url.contains("GVP-VOTW"), url)
          Right(
            Response(
              Status(200),
              Vector.empty,
              Content.utf8(
                if url.contains("StartDateYear%3E%3D-2000+") then CatalogueOracle.gvpFixture
                else """{"type":"FeatureCollection","features":[],"numberMatched":0}"""
              )
            )
          )
        )
        val bundled = Source.fromResource("reference.conf")
        val document = try bundled.mkString
        finally bundled.close()
        val layers = Layers
          .of(
            document,
            Layers.UserFile(path = None, text = Some("histmersion.events.gvp.request-interval-ms = 0")),
            Map.empty
          )
          .toOption
          .get
        val pluginSettings = PluginHostConfig.settings(layers.resolved).toOption.get
        val plugins = PluginBoot(
          getClass.getClassLoader,
          pluginSettings,
          Map.empty,
          TestComposition.clock,
          IdSource.counting(TestComposition.clock.instant())
        )
          .generation(layers.resolved, PluginSet.empty, PluginSet.Rebuild.Everything)(using outbound)
        val catalogues = RegisteredCatalogues(
          Live.fixed(plugins),
          Guarded(Duration.ofSeconds(5L), TestComposition.clock, ProviderCalled.Journal.none),
          outbound,
          TestComposition.clock,
          Live.fixed(TestComposition.bundledEvents.wikidata)
        )
        val eventJobs = TestComposition.eventJobs(
          EventImportService(
            transactor = database.transactor,
            repository = PostgresEventImportRepository(eventRepository),
            geometry = GeometryCodec(),
            clock = TestComposition.clock
          ),
          eventLinks,
          catalogues
        )
        val composition =
          TestComposition(reference, Vector(loopback), TestComposition.owner)
            .composition(
              places,
              TestComposition.placesLimits,
              periods,
              sources,
              gazetteer,
              TestComposition.gazetteerFiles,
              TestComposition.gazetteerLimits,
              TestComposition.gazetteerSettings,
              events = events,
              placeScope = placeScope,
              eventLinks = eventLinks,
              eventJobs = eventJobs,
              attestations = AttestationService(database.transactor, PostgresAttestationRepository(), passageSource)
            )
        def drainJobs(): Unit =
          val _ = composition.authorizer.lend(Grant.CatalogueWrite, Principal.Local)(composition.runner.drain())
        def drainEvents(): Unit =
          given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
          given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
          assertEquals(composition.eventsRunner.drain(), Right(()))
        val options = composition.options
        val served = composition.served.toList
        val server = NettySyncServer(options).host("127.0.0.1").port(0)
        val binding = summon[Scope].lending(server.addEndpoints(served).start())
        val backend = DefaultSyncBackend()
        try
          @tailrec
          def replay(steps: List[CatalogueOracle.Step], lastAnswer: String, renamedAnswer: String): Unit =
            if steps.nonEmpty then
              val step = steps.head
              if step.header == "places rebuild" then
                val restore = connection.createStatement()
                try
                  CatalogueOracle
                    .resource("fixture.sql")
                    .linesIterator
                    .filter(_.startsWith("INSERT INTO public.findings "))
                    .foreach(line =>
                      val _ = restore.execute(line)
                    )
                finally restore.close()
              val isJobStep = step.header == "places build-hierarchy job"
              val (path, requestBody) =
                if isJobStep then ("", "")
                else requests.getOrElse(step.header, fail(s"no replay request for ${step.header}"))
              val effectivePath =
                if step.header == "attestation patch" then
                  val id = parsed(renamedAnswer).asObject
                    .flatMap(_("id"))
                    .flatMap(_.asNumber)
                    .flatMap(_.toLong)
                    .getOrElse(fail(s"no attestation id in $renamedAnswer"))
                  s"/api/attestations/${id.toString}"
                else path
              val target =
                Uri
                  .parse(s"http://127.0.0.1:${binding.port}$effectivePath")
                  .getOrElse(fail(s"bad oracle path $effectivePath"))
              val isText = step.header.startsWith("places import")
              val method =
                methods.getOrElse(
                  step.header,
                  if step.header == "attestation patch" then Method.PATCH else Method.POST
                )
              val answer =
                if isJobStep then
                  drainJobs()
                  val jobId = parsed(lastAnswer).asObject
                    .flatMap(obj => obj("job").orElse(obj("id")))
                    .flatMap(_.asString)
                    .getOrElse(fail(s"no job id in $lastAnswer"))
                  basicRequest
                    .get(Uri.parse(s"http://127.0.0.1:${binding.port}/api/jobs/$jobId").getOrElse(fail("bad job uri")))
                    .send(backend)
                else if requestBody.isEmpty then basicRequest.method(method, target).send(backend)
                else if isText then
                  basicRequest
                    .method(method, target)
                    .header("Content-Type", "text/plain")
                    .body(requestBody)
                    .send(backend)
                else
                  basicRequest
                    .method(method, target)
                    .header("Content-Type", "application/json")
                    .body(requestBody)
                    .send(backend)
              val completed = if step.header == "events import gvp" then
                assertEquals(answer.code.code, 202, answer.body.toString)
                drainEvents()
                val id = parsed(answer.body.fold(identity, identity)).asObject.flatMap(_("id")).flatMap(_.asString).get
                basicRequest.get(Uri.parse(s"http://127.0.0.1:${binding.port}/api/jobs/$id").toOption.get).send(backend)
              else answer
              val actual = completed.body.fold(identity, identity)
              val expectedStatus = step.body.takeWhile(_ != ' ')
              assertEquals(completed.code.code, expectedStatus.toInt, s"${step.header} answered $actual")
              val expectedBody = step.body.drop(expectedStatus.length).trim
              if expectedStatus == "400" then
                val error = parsed(actual).asObject.getOrElse(fail(s"${step.header} did not answer an error: $actual"))
                assertEquals(error("outcome").flatMap(_.asString), Some("Usage"), actual)
                val problems = error("problems").flatMap(_.asArray).toVector.flatten
                assertEquals(problems.size, 1, actual)
                val problem =
                  problems.head.asObject.getOrElse(fail(s"${step.header} did not answer a problem: $actual"))
                val (group, problemCase) =
                  if step.header.startsWith("attestation") then ("attestation", "UnknownTarget")
                  else if step.header.startsWith("event") then
                    ("event", eventRefusedCases.getOrElse(step.header, fail(s"no expected case for ${step.header}")))
                  else ("place", refusedCases.getOrElse(step.header, fail(s"no expected case for ${step.header}")))
                assertEquals(problem("group").flatMap(_.asString), Some(group), actual)
                assertEquals(problem("case").flatMap(_.asString), Some(problemCase), actual)
              else if expectedStatus == "404" then
                val error = parsed(actual).asObject.getOrElse(fail(s"${step.header} did not answer an error: $actual"))
                assertEquals(error("outcome").flatMap(_.asString), Some("NotFound"), actual)
                val problems = error("problems").flatMap(_.asArray).toVector.flatten
                assertEquals(problems.size, 1, actual)
                val problem =
                  problems.head.asObject.getOrElse(fail(s"${step.header} did not answer a problem: $actual"))
                assertEquals(problem("group").flatMap(_.asString), Some("source"), actual)
                assertEquals(problem("case").flatMap(_.asString), Some("Missing"), actual)
              else
                assertEquals(
                  canonical(normalised(parsed(actual))),
                  canonical(normalised(CatalogueOracle.currentJobShape(parsed(expectedBody)))),
                  step.header
                )
              replay(
                steps = steps.tail,
                lastAnswer = actual,
                renamedAnswer = if step.header == "attestation renamed place" then actual else renamedAnswer
              )
          replay(
            steps = CatalogueOracle.plan.collect {
              case (step, CatalogueOracle.Verdict.Same) if step.file == "written" => step
            }.toList,
            lastAnswer = "",
            renamedAnswer = ""
          )
        finally backend.close()
      }
    }

  test(
    "the gazetteer: the bundled seed, its sources, a pinned extract and a drop folder loaded, the geocoder, as recorded"
  ):
    withScratch("catalogue_oracle_gazetteer") { (_, database, _) =>
      val tmp = "target/gazetteer-oracle-suite"
      val scratch =
        Files.mount(Location.Scratch, Root.lift.parsed(Raw.of(tmp)).toOption.getOrElse(fail("no root"))) match
          case Left(problems) => fail(problems.toString)
          case Right(mounted) => mounted
      put(scratch, relative = "gaz-init/places/regions.json", text = SeedRegions)
      put(scratch, relative = "gaz-init/places/sites/sites.json", text = SeedSites)
      put(scratch, relative = "gaz-init/gazetteer/extracts.json", text = ManifestJson)
      putResource(
        scratch,
        relative = "gaz-extracts/geonames-fixture.ndjson.gz",
        resource = "/gazetteer/geonames-fixture.ndjson.gz"
      )
      List("zzgaz_hittite.jsonld", "zzgaz_kultepe.tsv", "zzgaz_kultepe.meta.json").foreach { f =>
        putResource(scratch, relative = s"gaz-lpf/$f", resource = s"/gazetteer/lpf/$f")
      }
      val periods =
        PeriodService(
          database.transactor,
          PostgresPeriodRepository(),
          PeriodService.Site(TestComposition.clock)
        )
      val periodSeed = Source.fromResource("periods/periodo-seed.json")
      val seedText =
        try periodSeed.mkString
        finally periodSeed.close()
      val seedBody = PeriodsOperations.DatasetBody.lift.carried(ServerText.lifted(seedText))
      val sources = PeriodsSources(
        seedDocument = () => Right(seedBody),
        download = _ => Left(NonEmptyVector.one(HistoricalPeriod.Problem.UnknownSource)),
        collections = Vector.empty
      )
      val places =
        PlaceService(
          database.transactor,
          PostgresPlaceRepository(GazetteerService.ToleranceKm(10.0)),
          PlaceService.Site(modernFrom = Year(1500L))
        )
      val gazetteer =
        GazetteerService(
          database.transactor,
          PostgresGazetteerRepository(),
          GazetteerService.Site(
            placeholderMin = Geocode.PlaceholderMin(4),
            openStartWindowYears = Gazetteer.WindowYears(300),
            pointAreaKinds = Gazetteer.DefaultPointAreaKinds.toSet,
            batch = GazetteerService.BatchSize(1000)
          )
        )
      val gazetteerSteps = CatalogueOracle.steps("gazetteer")
      def oracleStep(name: String): CatalogueOracle.Step =
        gazetteerSteps.find(_.header == name).getOrElse(fail(s"no oracle step $name"))
      Scope.supervised {
        given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
        val gazetteerFiles: Gazetteer.Files^ =
          (
            Files.mount(Location.GazetteerFolder, rootOf(s"$tmp/gaz-init")),
            Files.mount(Location.GazetteerExtracts, rootOf(s"$tmp/gaz-extracts")),
            Files.mount(Location.GazetteerDrop, rootOf(s"$tmp/gaz-lpf")),
            Files.mount(Location.GazetteerSeed, rootOf(s"$tmp/gaz-init/places"))
          ) match
            case (Right(folder), Right(extracts), Right(drop), Right(seed)) =>
              StorageGazetteerFiles(
                manifestKey = Gazetteer.Files.Name("gazetteer/extracts.json"),
                folder = folder,
                extracts = extracts,
                drop = drop,
                seed = seed,
                http = TestComposition.offline,
                grants = Grants.none
              )
            case _ => fail("the gazetteer's fixture folders did not mount")
        val composition =
          TestComposition(reference, Vector(loopback), TestComposition.owner)
            .composition(
              places,
              TestComposition.placesLimits,
              periods,
              sources,
              gazetteer,
              gazetteerFiles,
              TestComposition.gazetteerLimits,
              TestComposition.gazetteerSettings
            )
        def drainJobs(): Unit =
          val _ = composition.authorizer.lend(Grant.CatalogueWrite, Principal.Local)(composition.runner.drain())
        val options = composition.options
        val served = composition.served.toList
        val server = NettySyncServer(options).host("127.0.0.1").port(0)
        val binding = summon[Scope].lending(server.addEndpoints(served).start())
        val backend = DefaultSyncBackend()
        def get(path: String): (Int, String) =
          val answer = basicRequest
            .get(Uri.parse(s"http://127.0.0.1:${binding.port}$path").getOrElse(fail(s"bad oracle path $path")))
            .send(backend)
          (answer.code.code, answer.body.fold(identity, identity))
        def post(path: String, body: String = ""): (Int, String) =
          val request = basicRequest.post(
            Uri.parse(s"http://127.0.0.1:${binding.port}$path").getOrElse(fail(s"bad oracle path $path"))
          )
          val answer =
            if body.isEmpty then request.send(backend)
            else request.header("Content-Type", "application/json").body(body).send(backend)
          (answer.code.code, answer.body.fold(identity, identity))
        def mcp(tool: String, arguments: Json): String =
          val answer = basicRequest
            .post(Uri.parse(s"http://127.0.0.1:${binding.port}/mcp").getOrElse(fail("bad /mcp")))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json, text/event-stream")
            .body(toolCall(tool, arguments))
            .send(backend)
          val actual = answer.body.fold(identity, identity)
          assertEquals(answer.code.code, 200, actual)
          gazText(text = toolAnswer(actual), tmp = tmp).stripSuffix("\n")
        def check(name: String, status: Int, actual: String): Unit =
          val step = oracleStep(name)
          val expectedStatus = step.body.takeWhile(_ != ' ')
          assertEquals(status, expectedStatus.toInt, s"$name answered $actual")
          val expectedBody = step.body.drop(expectedStatus.length).trim
          assertEquals(
            canonical(gazNormalised(parsed(actual), tmp = tmp)),
            canonical(gazNormalised(CatalogueOracle.currentJobShape(parsed(expectedBody)), tmp = tmp)),
            name
          )
        def checkText(name: String, actual: String): Unit =
          val step = oracleStep(name)
          assertEquals(gazText(text = actual, tmp = tmp).stripSuffix("\n"), step.body.stripSuffix("\n"), name)
        def jobStep(name: String, started: (Int, String)): Unit =
          check(name = name, started._1, actual = started._2)
          drainJobs()
          val id = parsed(started._2).asObject.flatMap(_("id")).flatMap(_.asString).getOrElse(fail("no job id"))
          val job = get(s"/api/jobs/$id")
          if CatalogueOracle.isGazetteerSame(s"$name, the job") then
            check(name = s"$name, the job", job._1, actual = job._2)
        try
          CatalogueOracle.plan
            .collect {
              case (step, verdict) if step.file == "gazetteer" && verdict == CatalogueOracle.Verdict.Same =>
                step
            }
            .filterNot(_.header.endsWith(", the job"))
            .foreach { step =>
              def once(call: => (Int, String), name: String): Unit =
                val r = call
                check(name = name, r._1, actual = r._2)
              step.header match
                case "sources before"           => once(get("/api/places/sources"), "sources before")
                case "sources after"            => once(get("/api/places/sources"), "sources after")
                case "init"                     => jobStep("init", post(path = "/api/init"))
                case "places after the seed"    => once(get("/api/places?q=Zztell"), "places after the seed")
                case "the seed's tree"          => once(get("/api/places/zzs_shore/tree"), "the seed's tree")
                case "load geonames, a dry run" =>
                  jobStep("load geonames, a dry run", post(path = "/api/places/load?source=geonames"))
                case "load geonames" =>
                  jobStep("load geonames", post(path = "/api/places/load?source=geonames&apply=true"))
                case "load tgn, its file missing" =>
                  jobStep("load tgn, its file missing", post(path = "/api/places/load?source=tgn&apply=true"))
                case "load lpf" => jobStep("load lpf", post(path = "/api/places/load?source=lpf&apply=true"))
                case "places after the loads" => once(get("/api/places?q=zzgaz"), "places after the loads")
                case "a loaded place"         => once(get("/api/places?q=Hattusas"), "a loaded place")
                case "a name by hand"         =>
                  once(
                    post(path = "/api/places/zzs_ford/names", body = """{"name":"Zzcrossing","lang":"en"}"""),
                    "a name by hand"
                  )
                case "an override" =>
                  once(
                    post(
                      path = "/api/places/zzs_ford/override",
                      body = """{"kind":"polity","periodStart":-1500,"periodEnd":-1000,"reason":"dug"}"""
                    ),
                    "an override"
                  )
                case "a place by hand" =>
                  once(
                    post(
                      path = "/api/places",
                      body = """{"label":"Zzcairn","kind":"site","lon":34.7,"lat":40.1,"source":"survey"}"""
                    ),
                    "a place by hand"
                  )
                case "rebuild"             => once(post(path = "/api/places/rebuild"), "rebuild")
                case "tool place_names {}" =>
                  checkText(name = "tool place_names {}", actual = mcp("place_names", Json.obj()))
                case "tool place_names {\"placeId\":\"zzs_ford\"}" =>
                  checkText(
                    name = "tool place_names {\"placeId\":\"zzs_ford\"}",
                    actual = mcp("place_names", Json.obj("place" -> Json.fromString("zzs_ford")))
                  )
                case "tool place_override {}" =>
                  checkText(name = "tool place_override {}", actual = mcp("place_overrides", Json.obj()))
                case "tool place_override {\"placeId\":\"zzs_ford\"}" =>
                  checkText(
                    name = "tool place_override {\"placeId\":\"zzs_ford\"}",
                    actual = mcp("place_overrides", Json.obj("place" -> Json.fromString("zzs_ford")))
                  )
                case "tool places {\"query\":\"zzs\"}" =>
                  checkText(
                    name = "tool places {\"query\":\"zzs\"}",
                    actual = mcp("places", Json.obj("q" -> Json.fromString("zzs")))
                  )
                case "tool places {\"id\":\"zzs_vale\",\"asOf\":-1500}" =>
                  checkText(
                    name = "tool places {\"id\":\"zzs_vale\",\"asOf\":-1500}",
                    actual = mcp("place", Json.obj("id" -> Json.fromString("zzs_vale"), "asOf" -> Json.fromInt(-1500)))
                  )
                case h if h.startsWith("geocode ") =>
                  val rest = h.stripPrefix("geocode ")
                  val atText = rest.substring(rest.lastIndexOf(' ') + 1)
                  val beforeAt = rest.substring(0, rest.lastIndexOf(' '))
                  val hintText = beforeAt.substring(beforeAt.lastIndexOf(' ') + 1)
                  val name = beforeAt.substring(0, beforeAt.lastIndexOf(' '))
                  val at = atText match
                    case "-"            => None
                    case "-1500..-1400" => Some(Place.Period(start = Some(Year(-1500L)), end = Some(Year(-1400L))))
                    case "-1300..-1200" => Some(Place.Period(start = Some(Year(-1300L)), end = Some(Year(-1200L))))
                    case other          => fail(s"bad period $other")
                  val hint = hintText match
                    case "site"   => Geocode.KindHint.Site
                    case "region" => Geocode.KindHint.Region
                    case "water"  => Geocode.KindHint.Water
                    case _        => Geocode.KindHint.Unknown
                  val resolution = gazetteer.geocode(
                    name = Geocode.Attempt.Name.lift.carried(ServerText.lifted(name)),
                    hint = hint,
                    at = at,
                    placeholderMin = Geocode.PlaceholderMin(4)
                  )
                  val answer = resolution.toOption.flatten.fold("none") { res =>
                    s"${res.describe.shown} at ${res.lon.shown} ${res.lat.shown} approximate=${res.approximate.map(a => a.describe.shown).mkString("; ")}"
                  }
                  checkText(name = h, actual = answer)
                case other => fail(s"no replay request for gazetteer step $other")
            }
        finally backend.close()
      }
    }

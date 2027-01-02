package com.histmersion
package server

import api.catalogue.events.EventCataloguesOperations
import api.catalogue.gazetteer.{Gazetteer as WireGazetteer, GazetteerOperations}
import api.catalogue.places.{Place as WirePlace, PlacesOperations}
import config.plugins.PluginHostConfig
import config.settings.Layers
import domain.catalogue.gazetteer.{CatalogueJobs, Gazetteer, GazetteerControllers, GazetteerService, Geocode}
import domain.catalogue.places.{CatalogueState, Place}
import domain.catalogue.places.refinement.Service as RefinementService
import domain.catalogue.places.refinement.SiteType
import domain.kernel.creator.Creator
import domain.kernel.entity.IdSource
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import kernel.boundary.text.Show.shown
import operations.grant.Grant
import plugin.api.{Json, SiteTypeRefiner, Text}
import util.database.SharedState
import util.http.{Http, Response, Status, Url}
import util.jobs.Job
import util.jobs.verified.Stage
import util.plugins.{PluginSet, ProviderCalled}
import util.plugins.guard.Guarded
import util.runtime.{Live, Scope}
import util.settings.Access
import util.storage.Content

import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend, UriContext}
import sttp.tapir.server.netty.sync.NettySyncServer

import java.io.ByteArrayOutputStream
import java.time.Duration
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.{ZipEntry, ZipOutputStream}

import scala.io.Source

final class CataloguePluginsHostSuite extends FunSuite:
  private def refinementRequest(
      dryRun: WirePlace.RefineBody.DryRun = WirePlace.RefineBody.DryRun(literal = false),
      refresh: WirePlace.RefineBody.Refresh = WirePlace.RefineBody.Refresh(literal = false),
      limit: Option[WirePlace.RefineBody.Limit] = None
  ): WirePlace.RefineBody = WirePlace.RefineBody(dryRun = Some(dryRun), refresh = Some(refresh), limit = limit)
  private def reference: String =
    val source = Source.fromResource("reference.conf")
    try source.mkString
    finally source.close()

  private def generation(http: Http): PluginSet =
    val layers = Layers.of(reference, Layers.UserFile.none, Map.empty).toOption.get
    val settings = PluginHostConfig.settings(layers.resolved).toOption.get
    PluginBoot(
      getClass.getClassLoader,
      settings,
      Map.empty,
      TestResearchDefaults.clock,
      IdSource.counting(TestResearchDefaults.clock.instant())
    )
      .generation(layers.resolved, PluginSet.empty, PluginSet.Rebuild.Everything)(using http)

  test("SPI and domain refinement vocabularies have the same explicit wire values"):
    val parsed =
      SiteTypeRefiner.Kind.values.toVector.map(kind => SiteType.Kind.parse(SiteType.Kind.Wire.lift.carried(kind.wire)))
    assert(parsed.forall(_.isRight))
    assertEquals(parsed.collect { case Right(kind) => kind }.toSet, SiteType.Kind.values.toSet)

  test("site type refinement queues a real guarded job, persists its answer and skips it on repeat"):
    given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
    val requests = AtomicReference(Vector.empty[Url])
    val http = Http.scripted(request =>
      val _ = requests.updateAndGet(_ :+ request.url)
      Right(
        Response(
          Status(200),
          Vector.empty,
          Content.utf8(
            """{"entities":{"Q1":{"claims":{"P31":[{"mainsnak":{"datavalue":{"value":{"id":"Q44539"}}}}]}}}}"""
          )
        )
      )
    )
    val place = Place(
      Place.Id("wikidata_q1"),
      Place.Label("Crafted mapped site"),
      importSource = Some(Place.ImportSource("wikidata"))
    )
    val state =
      SharedState(CatalogueState(places = Map(place.id -> place), placements = Set("zzrefine" -> place.id)))
    val composition = TestResearchComposition
      .Boot(
        reference,
        Vector.empty,
        TestResearchDefaults.owner,
        plugins = Live.fixed(generation(http)),
        siteTypes = RefinementService.InMemory(state),
        outbound = http
      )
      .composition
    assert(
      composition.placesHandlers
        .answer(PlacesOperations.SiteTypesRefine, refinementRequest(), Principal.Anonymous)
        .isLeft
    )
    val started = composition.placesHandlers
      .answer(PlacesOperations.SiteTypesRefine, refinementRequest(), Principal.Local)
      .toOption
      .get
    assertEquals(started.kind.shown, "site-types")
    assertEquals(started.status.shown, "queued")
    assertEquals(state.get().places(place.id).siteTypeAsked, Place.Asked.Never)
    composition.refinement.drain()
    assertEquals(state.get().places(place.id).siteType.map(_.shown), Some("sanctuary"))
    assertEquals(
      composition.jobs.findWritten(Job.Written.lift.carried(started.id)).toOption.map(_.creator),
      Some(Creator.Unattributed(Creator.Surface.Rest))
    )
    assertEquals(
      composition.jobs.findWritten(Job.Written.lift.carried(started.id)).toOption.map(_.stage),
      Some(Stage.Done)
    )
    val repeated = composition.placesHandlers
      .answer(PlacesOperations.SiteTypesRefine, refinementRequest(), Principal.Local)
      .toOption
      .get
    assertEquals(repeated.status.shown, "queued")
    composition.refinement.drain()
    assertEquals(requests.get().size, 1)

    val dry = composition.placesHandlers
      .answer(
        PlacesOperations.SiteTypesRefine,
        refinementRequest(
          dryRun = WirePlace.RefineBody.DryRun(literal = true),
          refresh = WirePlace.RefineBody.Refresh(literal = true)
        ),
        Principal.Local
      )
      .toOption
      .get
    assertEquals(dry.status.shown, "queued")
    composition.refinement.drain()
    assertEquals(requests.get().size, 1)
    val refresh = composition.placesHandlers
      .answer(
        PlacesOperations.SiteTypesRefine,
        refinementRequest(
          refresh = WirePlace.RefineBody.Refresh(literal = true),
          limit = Some(WirePlace.RefineBody.Limit(1))
        ),
        Principal.Local
      )
      .toOption
      .get
    composition.refinement.drain()
    assertEquals(
      composition.jobs.findWritten(Job.Written.lift.carried(refresh.id)).toOption.map(_.stage),
      Some(Stage.Done)
    )
    assertEquals(requests.get().size, 2)

  test("an unanswered Wikidata site fails the job and remains eligible for retry"):
    given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
    val http = Http.scripted(_ => Right(Response(Status(200), Vector.empty, Content.utf8("""{"entities":{}}"""))))
    val place =
      Place(Place.Id("wikidata_q1"), Place.Label("Missing item"), importSource = Some(Place.ImportSource("wikidata")))
    val state =
      SharedState(CatalogueState(places = Map(place.id -> place), placements = Set("zzrefine" -> place.id)))
    val service = RefinementService.InMemory(state)
    val composition = TestResearchComposition
      .Boot(
        reference,
        Vector.empty,
        TestResearchDefaults.owner,
        plugins = Live.fixed(generation(http)),
        siteTypes = service,
        outbound = http
      )
      .composition
    val started = composition.placesHandlers
      .answer(PlacesOperations.SiteTypesRefine, refinementRequest(), Principal.Local)
      .toOption
      .get
    composition.refinement.drain()
    assertEquals(
      composition.jobs.findWritten(Job.Written.lift.carried(started.id)).toOption.map(_.stage),
      Some(Stage.Failed)
    )
    assertEquals(service.pending().toOption.get.size, 1)

  test("a refinement limit bounds writes and upstream item requests"):
    given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
    val requests = AtomicReference(Vector.empty[Url])
    val http = Http.scripted(request =>
      val _ = requests.updateAndGet(_ :+ request.url)
      Right(
        Response(Status(200), Vector.empty, Content.utf8("""{"entities":{"Q1":{"claims":{}},"Q2":{"claims":{}}}}"""))
      )
    )
    val places = Vector(
      Place(Place.Id("wikidata_q1"), Place.Label("First"), importSource = Some(Place.ImportSource("wikidata"))),
      Place(Place.Id("wikidata_q2"), Place.Label("Second"), importSource = Some(Place.ImportSource("wikidata")))
    )
    val state = SharedState(
      CatalogueState(
        places = places.map(place => place.id -> place).toMap,
        placements = Set("zzrefine1" -> places(0).id, "zzrefine2" -> places(1).id)
      )
    )
    val service = RefinementService.InMemory(state)
    val composition = TestResearchComposition
      .Boot(
        reference,
        Vector.empty,
        TestResearchDefaults.owner,
        plugins = Live.fixed(generation(http)),
        siteTypes = service,
        outbound = http
      )
      .composition
    val started = composition.placesHandlers
      .answer(
        PlacesOperations.SiteTypesRefine,
        refinementRequest(limit = Some(WirePlace.RefineBody.Limit(1))),
        Principal.Local
      )
      .toOption
      .get
    assertEquals(started.status.shown, "queued")
    composition.refinement.drain()
    assertEquals(service.pending().toOption.get.map(_.item.shown), Vector("Q2"))
    assertEquals(requests.get().size, 1)
    assert(requests.get().headOption.exists(_.shown.endsWith("ids=Q1")))
    assert(
      composition.placesHandlers
        .answer(
          PlacesOperations.SiteTypesRefine,
          refinementRequest(limit = Some(WirePlace.RefineBody.Limit(0))),
          Principal.Local
        )
        .isRight
    )
    composition.refinement.drain()
    assertEquals(service.pending(), Right(Vector.empty))
    assertEquals(requests.get().size, 2)

  test("both HTTP listings describe the registered plugins without calling an upstream"):
    val requests = AtomicReference(Vector.empty[Url])
    val http = Http.scripted(request =>
      val _ = requests.updateAndGet(_ :+ request.url)
      Right(Response(Status(404), Vector.empty, Content.utf8("")))
    )
    val plugins = Live.fixed(generation(http))
    val loopback = Access.Written("127.0.0.0/8").network.get
    val composition = TestResearchComposition
      .Boot(reference, Vector(loopback), TestResearchDefaults.owner, plugins = plugins)
      .composition
    assert(composition.eventCatalogues.answer(EventCataloguesOperations.List, (), Principal.Anonymous).isLeft)
    assert(composition.gazetteerHandlers.answer(GazetteerOperations.Sources, (), Principal.Anonymous).isLeft)
    Scope.supervisedWith(composition) {
      val server = NettySyncServer(composition.options).host("127.0.0.1").port(0)
      val binding = summon[Scope].lendingWith(composition)(server.addEndpoints(composition.endpoints.toList).start())
      val backend = DefaultSyncBackend()
      try
        Vector(
          "events/catalogues" -> Set("gvp", "noaa", "wikidata"),
          "places/sources" -> Set("awmc", "chronontology", "cliopatria")
        ).foreach { (path, expected) =>
          val response =
            basicRequest.get(uri"http://127.0.0.1:${binding.port}".withWholePath(s"/api/$path")).send(backend)
          assertEquals(response.code.code, 200)
          val json = Json.parse(response.body.fold(identity, identity)).toOption.get.asArray.get
          val key = if path.startsWith("events") then "id" else "key"
          val found = json.flatMap(_.asObject.flatMap(_(key)).flatMap(_.asString)).toSet
          assert(expected.subsetOf(found))
        }
      finally backend.close()
    }
    assertEquals(requests.get(), Vector.empty)

  test("refinement starts over HTTP with master's accepted job envelope"):
    val http = TestResearchDefaults.offline
    val plugins = Live.fixed(generation(http))
    val loopback = Access.Written("127.0.0.0/8").network.get
    val composition = TestResearchComposition
      .Boot(reference, Vector(loopback), TestResearchDefaults.owner, plugins = plugins)
      .composition
    Scope.supervisedWith(composition) {
      val server = NettySyncServer(composition.options).host("127.0.0.1").port(0)
      val binding = summon[Scope].lendingWith(composition)(server.addEndpoints(composition.endpoints.toList).start())
      val backend = DefaultSyncBackend()
      try
        Vector(false, true).foreach { dryRun =>
          val response = basicRequest
            .post(uri"http://127.0.0.1:${binding.port}/api/site-types/refine")
            .contentType("application/json")
            .body(s"""{"dryRun":$dryRun,"refresh":false,"limit":null}""")
            .send(backend)
          assertEquals(response.code.code, 202)
          val body = Json.parse(response.body.fold(identity, identity)).toOption.get.asObject.get
          assertEquals(body("kind").flatMap(_.asString), Some("site-types"))
          assertEquals(body("status").flatMap(_.asString), Some("queued"))
          assert(body("id").flatMap(_.asString).exists(_.nonEmpty))
          assertEquals(body("pending"), None)
          val about = body("detail").flatMap(_.asObject).flatMap(_("about")).flatMap(_.asString)
          val suffix = if dryRun then " (dry run)" else ""
          assertEquals(about, Some(s"site types of the Wikidata sites on the map$suffix"))
        }
      finally backend.close()
    }

  test("a discovered gazetteer fetch uses its grants and guard, imports stably and can run dry"):
    val response = Content.utf8(
      """{"features":[{"properties":{"TITLE":"Crafted region","PID":"123","P_TYPE":"region"},"geometry":null},{"properties":{"TITLE":"Second region","PID":"124","P_TYPE":"region"},"geometry":null}]}"""
    )
    val requests = AtomicReference(Vector.empty[Url])
    val http = Http.scripted(request =>
      val _ = requests.updateAndGet(_ :+ request.url)
      Right(Response(Status(200), Vector.empty, response))
    )
    val state = SharedState(CatalogueState.empty)
    val service = GazetteerService.InMemory(
      state,
      GazetteerService.Site(
        Geocode.PlaceholderMin(4),
        Gazetteer.WindowYears(300),
        Gazetteer.DefaultPointAreaKinds.toSet,
        GazetteerService.BatchSize(500)
      )
    )
    val registered = RegisteredGazetteers(
      Live.fixed(generation(http)),
      Guarded(Duration.ofSeconds(5L), TestResearchDefaults.clock, ProviderCalled.Journal.none),
      http,
      service,
      GazetteerService.BatchSize(1)
    )
    val composition = TestResearchComposition.Boot(reference, Vector.empty, TestResearchDefaults.owner).composition
    given Creator = Creator.Unattributed(Creator.Surface.Internal)
    def fetch(apply: GazetteerService.LoadApply) = composition.authorizer
      .lend(Grant.CatalogueWrite, Principal.Local) {
        registered.fetch(Gazetteer.SourceInfo.Key("awmc"), apply)
      }
      .flatten
    assert(fetch(GazetteerService.LoadApply.DryRun).isRight)
    assertEquals(state.get().places.size, 0)
    assert(fetch(GazetteerService.LoadApply.Apply).isRight)
    assertEquals(state.get().places.size, 2)
    val once = state.get().places
    val namesOnce = state.get().names
    assert(fetch(GazetteerService.LoadApply.Apply).isRight)
    assertEquals(state.get().places, once)
    assertEquals(state.get().names, namesOnce)
    val runner = CatalogueJobs(
      composition.jobs,
      service,
      composition.gazetteerFiles,
      composition.periods,
      composition.periodsSources,
      composition.periodsBounds,
      TestResearchDefaults.clock,
      composition.gazetteerSettings,
      registered
    )
    val controllers = GazetteerControllers(
      service,
      composition.gazetteerFiles,
      composition.jobs,
      runner,
      composition.gazetteerLimits,
      registered
    )
    val job = composition.authorizer
      .lend(Grant.CatalogueWrite, Principal.Local) {
        controllers.fetch(WireGazetteer.Source("awmc"), None)
      }
      .flatten
      .toOption
      .get
    assertEquals(job.kind.shown, "places-fetch")
    assert(composition.authorizer.lend(Grant.CatalogueWrite, Principal.Local)(runner.drain()).isRight)
    assertEquals(state.get().places, once)
    assertEquals(state.get().names, namesOnce)
    assertEquals(requests.get().size, 4)

  test("Cliopatria's ZIP fetch keeps its parent relation across one-record batches"):
    def zipped(json: String): Content =
      val bytes = ByteArrayOutputStream()
      val zip = ZipOutputStream(bytes)
      try
        zip.putNextEntry(ZipEntry("places.geojson"))
        Text.utf8Bytes(json).iterator.foreach(byte => zip.write(byte.toInt))
        zip.closeEntry()
      finally zip.close()
      Content.ofVector(bytes.toByteArray.toVector)
    val response = AtomicReference(
      zipped("""{"features":[{"properties":{"Name":"Crafted polity","FromYear":-100,"ToYear":-1},"geometry":null}]}""")
    )
    val http = Http.scripted(_ => Right(Response(Status(200), Vector.empty, response.get())))
    val state = SharedState(CatalogueState.empty)
    val service = GazetteerService.InMemory(
      state,
      GazetteerService.Site(
        Geocode.PlaceholderMin(4),
        Gazetteer.WindowYears(300),
        Set.empty,
        GazetteerService.BatchSize(1)
      )
    )
    val registered = RegisteredGazetteers(
      Live.fixed(generation(http)),
      Guarded(Duration.ofSeconds(5L), TestResearchDefaults.clock, ProviderCalled.Journal.none),
      http,
      service,
      GazetteerService.BatchSize(1)
    )
    val composition = TestResearchComposition.Boot(reference, Vector.empty, TestResearchDefaults.owner).composition
    given Creator = Creator.Unattributed(Creator.Surface.Internal)
    def fetched(apply: GazetteerService.LoadApply) = composition.authorizer
      .lend(Grant.CatalogueWrite, Principal.Local) {
        registered.fetch(Gazetteer.SourceInfo.Key("cliopatria"), apply)
      }
      .flatten
    assertEquals(fetched(GazetteerService.LoadApply.DryRun).map(_.relations.shown), Right("1"))
    assertEquals(state.get().relations.size, 0)
    assertEquals(fetched(GazetteerService.LoadApply.Apply).map(_.relations.shown), Right("1"))
    assertEquals(state.get().places.size, 2)
    assertEquals(state.get().relations.size, 1)
    assertEquals(fetched(GazetteerService.LoadApply.Apply).map(_.relations.shown), Right("1"))
    assertEquals(state.get().relations.size, 1)
    response.set(zipped("""{"features":[]}"""))
    assertEquals(fetched(GazetteerService.LoadApply.Apply).map(_.relations.shown), Right("0"))
    assertEquals(state.get().places.size, 0)
    assertEquals(state.get().relations.size, 0)

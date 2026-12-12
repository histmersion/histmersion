package com.histmersion
package server

import api.catalogue.events.EventCataloguesOperations
import api.catalogue.gazetteer.{Gazetteer as WireGazetteer, GazetteerOperations}
import config.plugins.PluginHostConfig
import config.settings.Layers
import domain.catalogue.gazetteer.{CatalogueJobs, Gazetteer, GazetteerControllers, GazetteerService, Geocode}
import domain.catalogue.places.CatalogueState
import domain.kernel.creator.Creator
import domain.kernel.principal.Principal
import kernel.boundary.text.Show.shown
import operations.grant.Grant
import plugin.api.{Json, Text}
import util.http.{Http, Response, Status, Url}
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
  private def reference: String =
    val source = Source.fromResource("reference.conf")
    try source.mkString
    finally source.close()

  private def generation(http: Http): PluginSet =
    val layers = Layers.of(reference, Layers.UserFile.none, Map.empty).toOption.get
    val settings = PluginHostConfig.settings(layers.resolved).toOption.get
    PluginBoot(getClass.getClassLoader, settings, Map.empty, TestComposition.clock)
      .generation(layers.resolved, PluginSet.empty, PluginSet.Rebuild.Everything)(using http)

  test("both HTTP listings describe the registered plugins without calling an upstream"):
    val requests = AtomicReference(Vector.empty[Url])
    val http = Http.scripted(request =>
      val _ = requests.updateAndGet(_ :+ request.url)
      Right(Response(Status(404), Vector.empty, Content.utf8("")))
    )
    val plugins = Live.fixed(generation(http))
    val loopback = Access.Written("127.0.0.0/8").network.get
    val composition = TestComposition(reference, Vector(loopback), TestComposition.owner, plugins = plugins).composition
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

  test("a discovered gazetteer fetch uses its grants and guard, imports stably and can run dry"):
    val response = Content.utf8(
      """{"features":[{"properties":{"TITLE":"Crafted region","PID":"123","P_TYPE":"region"},"geometry":null},{"properties":{"TITLE":"Second region","PID":"124","P_TYPE":"region"},"geometry":null}]}"""
    )
    val requests = AtomicReference(Vector.empty[Url])
    val http = Http.scripted(request =>
      val _ = requests.updateAndGet(_ :+ request.url)
      Right(Response(Status(200), Vector.empty, response))
    )
    val state = AtomicReference(CatalogueState.empty)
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
      Guarded(Duration.ofSeconds(5L), TestComposition.clock, ProviderCalled.Journal.none),
      http,
      service,
      GazetteerService.BatchSize(1)
    )
    val composition = TestComposition(reference, Vector.empty, TestComposition.owner).composition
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
      TestComposition.clock,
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
        controllers.fetch(WireGazetteer.Source("awmc"))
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
        zip.write(Text.utf8Bytes(json).iterator.toArray)
        zip.closeEntry()
      finally zip.close()
      Content.of(IArray.from(bytes.toByteArray))
    val response = AtomicReference(
      zipped("""{"features":[{"properties":{"Name":"Crafted polity","FromYear":-100,"ToYear":-1},"geometry":null}]}""")
    )
    val http = Http.scripted(_ => Right(Response(Status(200), Vector.empty, response.get())))
    val state = AtomicReference(CatalogueState.empty)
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
      Guarded(Duration.ofSeconds(5L), TestComposition.clock, ProviderCalled.Journal.none),
      http,
      service,
      GazetteerService.BatchSize(1)
    )
    val composition = TestComposition(reference, Vector.empty, TestComposition.owner).composition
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

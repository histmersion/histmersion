package com.histmersion
package server

import config.catalogue.EventsConfig
import config.plugins.PluginHostConfig
import config.settings.Layers
import domain.catalogue.events.{Event, EventJobs}
import domain.kernel.entity.IdSource
import domain.kernel.time.Year
import kernel.boundary.text.Show.shown
import plugin.api.{CatalogueEvent, Json}
import util.http.{Http, Response, Status}
import util.plugins.{PluginSet, ProviderCalled}
import util.plugins.guard.Guarded
import util.runtime.Live
import util.storage.Content

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.Duration

import scala.io.Source

final class RegisteredCataloguesSuite extends FunSuite:
  test("the production adapter discovers GVP, reads a guarded part and rereads its stored raw record"):
    val outbound = Http.scripted(request =>
      assert(request.url.shown.contains("GVP-VOTW"))
      Right(Response(Status(200), Vector.empty, Content.utf8(CatalogueOracle.gvpFixture)))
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
    val provider = Event.Catalogue("gvp")
    val query = EventJobs.Catalogues.Query(Some(Year(-2000L)), Year(-1000L), None)
    assert(catalogues.registered(provider).isDefined)
    val parts = catalogues.parts(provider, query).toOption.get
    assert(parts.nonEmpty)
    val page = catalogues.read(provider, parts.head, query).fold(problems => fail(problems.toString), identity)
    assertEquals(page.refused, Vector.empty)
    val record = page.records.find(_.providerId.shown == "13879").get
    assertEquals(record.provider, provider)
    assert(record.names.nonEmpty)
    assertEquals(catalogues.reread(record), Some(record))
    assertEquals(catalogues.registered(Event.Catalogue("missing")), None)
    assert(catalogues.read(Event.Catalogue("missing"), parts.head, query).isLeft)

  test("Wikidata names retain label order then alias order, trim and deduplicate"):
    val json = Json
      .parse("""{"entities":{"Q1":{
      "labels":{"en":{"value":" Battle "},"de":{"value":"Schlacht"}},
      "aliases":{"en":[{"value":"Battle"},{"value":" Siege "},{"value":" "}],"fr":[{"value":"Siège"}]}
    },"Q2":{"missing":true}}}""")
      .toOption
      .get
    assertEquals(
      RegisteredCatalogues.names(json),
      Some(
        Map(
          "Q1" -> Vector("Battle", "Schlacht", "Siege", "Siège").map(CatalogueEvent.Names.of),
          "Q2" -> Vector.empty
        )
      )
    )
    assertEquals(RegisteredCatalogues.names(Json.parse("""{"error":{"code":"maxlag"}}""").toOption.get), None)
    assertEquals(RegisteredCatalogues.names(Json.parse("[]").toOption.get), None)
    assertEquals(RegisteredCatalogues.names(Json.parse("{}").toOption.get), Some(Map.empty))

  test("Wikidata names request preserves the configured API, languages and item batch"):
    val settings = TestComposition.bundledEvents.wikidata
      .modify(_.languages)
      .setTo(EventsConfig.Wikidata.Languages(" de, fr ,en "))
    assertEquals(
      RegisteredCatalogues.namesUrl(settings, Vector("Q1", "Q2")).plain,
      s"${settings.apiUrl.shown}?action=wbgetentities&format=json&formatversion=2&props=labels%7Caliases" +
        "&languages=de%7Cfr%7Cen&ids=Q1%7CQ2"
    )

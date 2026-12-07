package com.histmersion.plugin.testkit

import com.histmersion.domain.kernel.problem.Outcome
import com.histmersion.plugin.api.{
  CatalogueEvent,
  CatalogueQuery,
  EventCatalogue,
  GazetteerPlace,
  Plugin,
  Registry,
  Year
}
import com.histmersion.util.http.{Response, Status, Url}
import com.histmersion.util.plugins.{CopyLimit, PluginSet}
import com.histmersion.util.storage.Content
import java.time.{Clock, Duration, Instant, ZoneOffset}
import munit.FunSuite

final class PluginCataloguesSuite extends FunSuite:
  private val plugin = Plugin.Info.Id("testkit-probe")
  private val catalogue = Registry.Id("probe-catalogue")
  private val gazetteer = Registry.Id("probe-gazetteer")
  private val query = CatalogueQuery(None, Year(2026))
  private val site = PluginHarness.Site(
    Map.empty,
    Clock.fixed(Instant.parse("2026-12-07T12:00:00Z"), ZoneOffset.UTC),
    Duration.ofSeconds(5L),
    getClass.getClassLoader,
    PluginHarness.Host.none,
    CopyLimit(1024L)
  )
  private val mode = HttpMode.Stub(
    Vector(Url("https://zq.example/events"), Url("https://zq.example/places"))
      .map(url => url -> Response(Status(200), Vector.empty, Content.utf8("{}")))
      .toMap
  )

  test("the testkit discovers both kinds and borrows retained grants through guarded calls"):
    val answer = PluginHarness.run(plugin, PluginHarness.Block(""), mode, site) { harness =>
      assertEquals(harness.status, PluginSet.Status.Registered)
      val events = harness.catalogue(catalogue).fold(p => fail(p.toString), identity)
      assertEquals(events.describe.map(_.title.plain), Right("Crafted events"))
      assertEquals(events.parts(query), Right(Vector(EventCatalogue.ReadPart("one"))))
      val page =
        harness.readCatalogue(catalogue, EventCatalogue.ReadPart("one"), query).fold(p => fail(p.toString), identity)
      assertEquals(page.events.map(_.id), Vector(CatalogueEvent.Id("fixture")))
      assertEquals(page.next.map(_.plain), Some("two"))
      assertEquals(events.reread(page.events.head), Right(Some(page.events.head)))
      val places = harness.gazetteer(gazetteer).fold(p => fail(p.toString), identity)
      assertEquals(places.describe.map(_.rights.licence.plain), Right("CC0-1.0"))
      assertEquals(harness.fetchGazetteer(gazetteer).map(_.map(_.id)), Right(Vector(GazetteerPlace.Id("fixture"))))
      assertEquals(harness.requests.size, 4)
      assertEquals(
        harness.readCatalogue(catalogue, EventCatalogue.ReadPart("ungranted"), query).left.map(_.head.outcome),
        Left(Outcome.Fault)
      )
      assertEquals(harness.requests.size, 4)
      assertEquals(
        events.parts(CatalogueQuery(Some(Year(2027)), Year(2026))).left.map(_.head.outcome),
        Left(Outcome.Usage)
      )
    }
    assertEquals(answer, Right(()))

  test("missing and disabled contributions are absent from both registries"):
    val answer = PluginHarness.run(plugin, PluginHarness.Block("enabled = false"), HttpMode.offline, site) { harness =>
      assertEquals(harness.catalogue(catalogue).left.map(_.head), Left(TestkitProblem.NoCatalogue(catalogue)))
      assertEquals(harness.gazetteer(gazetteer).left.map(_.head), Left(TestkitProblem.NoGazetteer(gazetteer)))
    }
    assertEquals(answer, Right(()))

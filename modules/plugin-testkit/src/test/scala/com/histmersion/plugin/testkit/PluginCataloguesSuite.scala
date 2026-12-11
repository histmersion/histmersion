package com.histmersion
package plugin.testkit

import domain.kernel.problem.Outcome
import plugin.api.{CatalogueEvent, CatalogueQuery, EventCatalogue, GazetteerPlace, Plugin, Registry, Year}
import util.http.{Response, Status, Url}
import util.plugins.{CopyLimit, PluginSet}
import util.storage.Content

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}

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

  test("the testkit discovers both kinds and uses the owning plugin's per-call grants"):
    val answer = PluginHarness.run(plugin, PluginHarness.Block(""), mode, site) { harness =>
      assertEquals(harness.status, PluginSet.Status.Registered)
      val events = harness.catalogue(catalogue).fold(p => fail(p.toString), identity)
      assertEquals(events.describe.map(_.title.plain), Right("Crafted events"))
      assertEquals(events.parts(query), Right(Vector(EventCatalogue.ReadPart("one"))))
      val page =
        harness.readCatalogue(catalogue, EventCatalogue.ReadPart("one"), query).fold(p => fail(p.toString), identity)
      assertEquals(page.events.map(_.id), Vector(CatalogueEvent.Id("fixture"), CatalogueEvent.Id(" ")))
      assertEquals(page.next.map(_.plain), Some("two"))
      assertEquals(events.reread(page.events.head), Right(Some(page.events.head)))
      val places = harness.gazetteer(gazetteer).fold(p => fail(p.toString), identity)
      assertEquals(places.describe.map(_.rights.licence.plain), Right("CC0-1.0"))
      assertEquals(harness.fetchGazetteer(gazetteer).map(_.map(_.id)), Right(Vector(GazetteerPlace.Id("fixture"))))
      assertEquals(harness.requests.size, 2)
      assertEquals(
        harness.readCatalogue(catalogue, EventCatalogue.ReadPart("ungranted"), query).left.map(_.head.outcome),
        Left(Outcome.Fault)
      )
      assertEquals(harness.requests.size, 2)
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

  test("the complete runners follow pages once, check each record and apply host dating and credit"):
    val answer = PluginHarness.run(plugin, PluginHarness.Block(""), mode, site) { harness =>
      val events = harness.readCatalogue(catalogue, query)
      assertEquals(events.parts, Vector(EventCatalogue.ReadPart("one")))
      assertEquals(events.pages.map(_.part), Vector(EventCatalogue.ReadPart("one"), EventCatalogue.ReadPart("two")))
      assertEquals(events.accepted.map(_.record.id), Vector(CatalogueEvent.Id("fixture"), CatalogueEvent.Id("dated")))
      assertEquals(events.refused.size, 1)
      val dated = events.accepted.lastOption.getOrElse(fail("no dated record"))
      assertEquals(dated.record.notBefore, Some(Year(77)))
      assertEquals(dated.record.notAfter, Some(Year(81)))
      assertEquals(dated.input.notBefore, None)
      assertEquals(events.failure, None)
      assertEquals(events.requests.size, 2)
      val places = harness.readGazetteer(gazetteer)
      assertEquals(places.accepted.flatMap(_.source).map(_.plain), Vector("Crafted fixture"))
      assertEquals(places.refused, Vector.empty)
      assertEquals(places.failure, None)
      assertEquals(places.requests.size, 1)
    }
    assertEquals(answer, Right(()))

  test("both per-call clients settle the contribution owner's credentials"):
    val peer = site
      .modify(_.host)
      .setTo(PluginHarness.Host.of("""histmersion.plugins.testkit-peer {
      enabled = true
      peer-key = "value:crafted-peer"
    }"""))
    val replies = HttpMode.Stub(
      Map(
        Url("https://zq.example/events") -> Response(Status(200), Vector.empty, Content.utf8("{}")),
        Url("https://zq.example/places") -> Response(Status(200), Vector.empty, Content.utf8("{}")),
        Url("https://zq.example/peer") -> Response(Status(200), Vector.empty, Content.utf8("{}"))
      )
    )
    val answer = PluginHarness.run(plugin, PluginHarness.Block("api-key = \"value:crafted-owner\""), replies, peer) {
      harness =>
        Vector(catalogue, Registry.Id("peer-catalogue")).foreach { id =>
          assert(harness.readCatalogue(id, EventCatalogue.ReadPart("one"), query).isRight)
        }
        Vector(gazetteer, Registry.Id("peer-gazetteer")).foreach(id => assert(harness.fetchGazetteer(id).isRight))
        assertEquals(harness.requests.size, 4)
    }
    assertEquals(answer, Right(()))

  test("a contribution cannot use a different plugin's credential setting"):
    val peer = site
      .modify(_.host)
      .setTo(PluginHarness.Host.of("""histmersion.plugins.testkit-peer {
      enabled = true
      foreign = true
    }"""))
    val answer = PluginHarness.run(plugin, PluginHarness.Block("api-key = \"value:crafted-owner\""), mode, peer) {
      harness =>
        assertEquals(
          harness
            .readCatalogue(Registry.Id("peer-catalogue"), EventCatalogue.ReadPart("one"), query)
            .left
            .map(_.head.outcome),
          Left(Outcome.Usage)
        )
        assertEquals(
          harness.fetchGazetteer(Registry.Id("peer-gazetteer")).left.map(_.head.outcome),
          Left(Outcome.Usage)
        )
        assertEquals(harness.requests, Vector.empty)
    }
    assertEquals(answer, Right(()))

  test("ungranted gazetteer HTTP is refused before reaching transport"):
    val answer =
      PluginHarness.run(plugin, PluginHarness.Block("gazetteer-url = \"https://outside.example/places\""), mode, site) {
        harness =>
          assertEquals(harness.fetchGazetteer(gazetteer).left.map(_.head.outcome), Left(Outcome.Fault))
          assertEquals(harness.requests, Vector.empty)
      }
    assertEquals(answer, Right(()))

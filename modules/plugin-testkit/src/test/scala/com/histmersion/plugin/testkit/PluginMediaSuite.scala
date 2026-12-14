package com.histmersion
package plugin.testkit

import plugin.api.{MediaMatchRule, MediaPlace, MediaTarget, Plugin, Registry}
import util.http.{Response, Status, Url}
import util.plugins.{CopyLimit, PluginSet}
import util.storage.Content

import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}

final class PluginMediaSuite extends FunSuite:
  private val site = PluginHarness.Site(
    Map.empty,
    Clock.fixed(Instant.parse("2026-12-14T06:00:00Z"), ZoneOffset.UTC),
    Duration.ofSeconds(5),
    getClass.getClassLoader,
    PluginHarness.Host.none,
    CopyLimit(1024L)
  )
  private val place = MediaPlace(MediaPlace.Id("fixture"), MediaPlace.Label("Crafted"))
  private val mode =
    HttpMode.Stub(Map(Url("https://zq.example/places") -> Response(Status(200), Vector.empty, Content.utf8("{}"))))

  test("an external API-only consumer exercises searched and Own media through the guarded host"):
    val result = PluginHarness.run(Plugin.Info.Id("testkit-probe"), PluginHarness.Block(""), mode, site) { harness =>
      assertEquals(harness.status, PluginSet.Status.Registered)
      val searched = Registry.Id("probe-media")
      val own = Registry.Id("probe-own-media")
      assertEquals(harness.media(searched).flatMap(_.describe).map(_.matchRule), Right(MediaMatchRule.Museum))
      assertEquals(harness.media(own).flatMap(_.describe).map(_.matchRule), Right(MediaMatchRule.Own))
      val items = harness.searchMedia(searched, place).toOption.get
      assertEquals(items.size, 2)
      assertEquals(items.count(_.isLeft), 1)
      val found = harness.mediaTargets(own, Vector(place), Vector.empty).toOption.get
      assertEquals(found.asked, Vector(MediaTarget.Id(MediaTarget.Places, MediaTarget.Id.Value("fixture"))))
      assertEquals(found.read.plain, 2)
      assertEquals(found.failed.size, 1)
      assertEquals(found.uses.map(_.rank.plain), Vector(0))
      assertEquals(found.uses.head.item.rights.map(_.licence.plain), Right("CC0-1.0"))
      assertEquals(
        harness.completeMedia(own, found.uses.map(_.item)).map(_.items.keySet),
        Right(Set(items.head.toOption.get.key))
      )
      assertEquals(harness.requests.size, 2)
    }
    assertEquals(result, Right(()))

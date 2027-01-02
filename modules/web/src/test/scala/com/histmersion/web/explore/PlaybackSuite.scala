package com.histmersion
package web.explore

import api.catalogue.events.Event
import api.kernel.time.Year
import api.library.Citekey
import web.kernel.map.{JsValue, Position}
import web.shell.Preview

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class PlaybackSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  private val playing =
    Playback(window = Regions(from = Year(-1200L), to = Year(-1191L)), fadeYears = 20.0, regionalFadeYears = 8.0)

  private def dated(kind: PointLayers.Kind, start: Double, end: Double): MapPoints =
    MapPoints(
      kind,
      Position.degrees(latitude = 37.0, longitude = 22.7),
      JsValue.record("periodStart" -> JsValue.Number(start), "periodEnd" -> JsValue.Number(end))
    )

  test("an event shows inside the playhead's years, fades over the fade years after it ends, and is absent before"):
    assertEquals(playing.alpha(start = -1195, end = -1195), 1.0)
    assertEquals(playing.alpha(start = -1250, end = -1210), 0.5)
    assertEquals(playing.alpha(start = -1250, end = -1221), 0.0)
    assertEquals(playing.alpha(start = -1150, end = -1100), 0.0)

  test("a fading event carries its fade in twentieths; the other kinds show only inside the playhead's years"):
    val fading = playing.shown(dated(PointLayers.Kind.Events, start = -1250, end = -1210))
    assertEquals(fading.flatMap(_.properties.field("fade").asNumber), Some(0.5))
    assertEquals(
      playing
        .shown(dated(PointLayers.Kind.Events, start = -1195, end = -1190))
        .map(_.properties.field("fade").asNumber),
      Some(None)
    )
    assertEquals(playing.shown(dated(PointLayers.Kind.Sites, start = -1250, end = -1210)), None)
    assert(playing.shown(dated(PointLayers.Kind.Sites, start = -1300, end = -1100)).isDefined)
    assertEquals(
      playing.shown(
        MapPoints(PointLayers.Kind.Events, Position.degrees(latitude = 0, longitude = 0), JsValue.record())
      ),
      None
    )

  test("an event playing carries its name onto the map; the other kinds do not"):
    def named(point: MapPoints): Boolean = point.properties.field("named") == JsValue.Flag(flag = true)
    assert(playing.shown(dated(PointLayers.Kind.Events, start = -1195, end = -1190)).exists(named))
    assert(playing.shown(dated(PointLayers.Kind.Sites, start = -1300, end = -1100)).exists(point => !named(point)))

  test("a regional event fades over the regional years and is marked for its own name style; a local one is not"):
    def regional(point: MapPoints): MapPoints =
      MapPoints(point.kind, point.at, point.properties.updated("scale", JsValue.Text("regional")))
    def marked(point: MapPoints): Boolean = point.properties.field("regional") == JsValue.Flag(flag = true)
    val era = regional(dated(PointLayers.Kind.Events, start = -1250, end = -1204))
    assertEquals(playing.shown(era).flatMap(_.properties.field("fade").asNumber), Some(0.5))
    assert(playing.shown(era).exists(marked))
    assertEquals(playing.shown(regional(dated(PointLayers.Kind.Events, start = -1250, end = -1210))), None)
    assert(playing.shown(dated(PointLayers.Kind.Events, start = -1250, end = -1210)).exists(point => !marked(point)))
    assert(
      playing
        .shown(regional(dated(PointLayers.Kind.Sites, start = -1300, end = -1100)))
        .exists(point => !marked(point))
    )

  test("a regional fade never lasts longer than the local one when its seconds are fewer"):
    holds(Prop.forAll(Gen.choose(-1300.0, -1191.0), Gen.choose(0.0, 100.0)) { (end, span) =>
      playing.regionalAlpha(start = end - span, end = end) <= playing.alpha(start = end - span, end = end) + 1e-9
    })

  test("a marker's hover names the source, place or event whose card it shows; a bubble names none"):
    val event = MapPoints(
      PointLayers.Kind.Events,
      Position.degrees(latitude = 0, longitude = 0),
      JsValue.record("id" -> JsValue.Text("vesuvius-79"))
    )
    assertEquals(HoverCard.target(event.feature.field("properties")), Some(Preview.Item.Event(Event.Id("vesuvius-79"))))
    val finding = MapPoints(
      PointLayers.Kind.Findings,
      Position.degrees(latitude = 0, longitude = 0),
      JsValue.record("citekey" -> JsValue.Text("cline2014"))
    )
    assertEquals(HoverCard.target(finding.feature.field("properties")), Some(Preview.Item.Source(Citekey("cline2014"))))
    assertEquals(
      HoverCard.target(event.feature.field("properties").updated("clusterKey", JsValue.Text("a|b"))),
      None
    )

  test("a fade never brightens as the playhead moves on, and stays between nothing and whole"):
    holds(Prop.forAll(Gen.choose(-3000.0, 0.0), Gen.choose(0.0, 500.0), Gen.choose(0.0, 300.0)) { (end, later, fade) =>
      val at = Playback(
        Regions(from = Regions.Signed.year(end), to = Regions.Signed.year(end + 5)),
        fadeYears = fade,
        regionalFadeYears = fade
      )
      val after =
        Playback(
          Regions(from = Regions.Signed.year(end + later), to = Regions.Signed.year(end + later + 5)),
          fadeYears = fade,
          regionalFadeYears = fade
        )
      val now = at.alpha(start = end - 10, end = end)
      val next = after.alpha(start = end - 10, end = end)
      next <= now + 1e-9 && now >= 0 && now <= 1 && next >= 0
    })

  test("the fade lasts as many years as the configured seconds of playback cover"):
    assertEquals(Playback.fadeYears(windowYears = 10, fadeMillis = 2500, tickMillis = 500), 50.0)
    assertEquals(Playback.fadeYears(windowYears = 10, fadeMillis = 2500, tickMillis = 0), 0.0)
    assertEquals(Playback.stepped(0.4321), 0.45)

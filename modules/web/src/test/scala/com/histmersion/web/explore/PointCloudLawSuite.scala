package com.histmersion
package web.explore

import api.kernel.style.Token
import kernel.boundary.dom.DomValue.writeProperty
import web.kernel.map.{Camera, JsValue, MapColour, Position, Viewport, Zoom}

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}
import org.scalajs.dom.{document, HTMLElement}

import scala.math.{abs, hypot, sqrt}

final class PointCloudLawSuite extends FunSuite:
  private val view = Viewport(
    Camera(Position.degrees(latitude = 40, longitude = 20), Zoom.level(5)),
    width = Viewport.Pixels.of(1000),
    height = Viewport.Pixels.of(700)
  )
  private val radius = Viewport.Pixels.of(8)
  private val palette = MarkerPalette(
    PeriodRamp(
      Vector(PeriodRamp.Stop(red = 68, green = 1, blue = 84), PeriodRamp.Stop(red = 253, green = 231, blue = 37))
    ),
    Regions(from = Regions.Signed.year(-100), to = Regions.Signed.year(100)),
    Map.empty
  )
  private def dated(index: Int, period: (Double, Double)): MapPoints =
    val original = point(index)
    MapPoints(
      original.kind,
      original.at,
      original.properties
        .updated("periodStart", JsValue.Number(period._1))
        .updated("periodEnd", JsValue.Number(period._2))
        .updated("confidence", JsValue.Text("high"))
    )
  private def point(index: Int): MapPoints = MapPoints(
    PointLayers.Kind.Findings,
    Position.degrees(latitude = 40 + index * 0.00001, longitude = 20),
    JsValue.record("id" -> JsValue.Text(index.toString), "label" -> JsValue.Text(s"point $index"))
  )
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  test("clustering partitions every point exactly once and preserves legend weight"):
    holds(Prop.forAll(Gen.choose(0, 100)) { total =>
      val points = Vector.tabulate(total)(point)
      val clusters = PointCloud.grouped(points, view, radius)
      clusters.flatMap(_.members).map(_.key).toSet == points.map(_.key).toSet &&
      clusters.map(_.members.size).sum == points.size && clusters.map(_.count.number).sum == points.size.toLong
    })

  test("clustering and keys are deterministic under input permutation"):
    val points = Vector.tabulate(30)(point)
    assertEquals(PointCloud.grouped(points, view, radius), PointCloud.grouped(points.reverse, view, radius))

  test("spiderfy preserves members, emits a leg for each and separates every marker"):
    val cloud = PointCloud.grouped(Vector.tabulate(10)(point), view, radius).head
    val features = cloud.features(view, radius, Set(cloud.key), palette)
    val markers = features.filter(_.field("geometry").field("type").asText.contains("Polygon"))
    assertEquals(
      markers.map(_.field("properties").field("pointKey").asText).toSet,
      cloud.members.map(point => Some(point.key.text)).toSet
    )
    assertEquals(features.count(_.field("geometry").field("type").asText.contains("LineString")), cloud.members.size)
    assertEquals(markers.map(_.field("geometry")).distinct.size, cloud.members.size)

  test("every marker polygon closes its ring and every coordinate is finite"):
    val cloud = PointCloud
      .grouped(
        PointLayers.Kind.values.toVector.zipWithIndex.map { (kind, index) =>
          val original = point(index)
          MapPoints(kind, original.at, original.properties)
        },
        view,
        radius
      )
      .head
    cloud
      .features(view, radius, Set(cloud.key), palette)
      .filter(_.field("geometry").field("type").asText.contains("Polygon"))
      .foreach { feature =>
        val ring = feature.field("geometry").field("coordinates").elements.head.elements
        assertEquals(ring.head, ring.last)
        assert(ring.flatMap(_.elements).forall(_.asNumber.exists(_.isFinite)))
      }

  test("a bubble whose members agree is one flat shape; one spanning the ramp is a ring over its gradient bands"):
    val agreeing = PointCloud.grouped(Vector(dated(0, (-10, 10)), dated(1, (-20, 20))), view, radius).head
    assertEquals(agreeing.features(view, radius, Set.empty, palette).size, 1)
    val spanning = PointCloud.grouped(Vector(dated(0, (-100, -100)), dated(1, (100, 100))), view, radius).head
    val features = spanning.features(view, radius, Set.empty, palette)
    val (rings, bands) = features.partition(_.field("properties").field("ring") != JsValue.Absent)
    assertEquals(rings.map(_.field("properties").field("n").asNumber), Vector(Some(2.0)))
    assertEquals(bands.size, PointCloud.Band.count)
    assert(bands.forall(_.field("properties").field("n") == JsValue.Absent))
    bands.foreach { band =>
      val ring = band.field("geometry").field("coordinates").elements.head.elements
      assertEquals(ring.head, ring.last)
      assert(ring.forall(position => position.elements.size == 2 && position.elements.forall(_.asNumber.isDefined)))
    }
    val fills = bands.flatMap(_.field("properties").field("fill").asText)
    assertEquals(fills.size, PointCloud.Band.count)
    assertEquals(fills.distinct.size, PointCloud.Band.count)

  test("the bands tile the bubble's disc: each band's arcs stay on the circle, between its two chords"):
    val r = Viewport.Pixels.of(10)
    PointCloud.Band
      .across(
        r,
        oldest = PeriodRamp.Colour.of(PeriodRamp.Stop(red = 0, green = 0, blue = 0)),
        newest = PeriodRamp.Colour.of(PeriodRamp.Stop(red = 255, green = 255, blue = 255))
      )
      .foreach { band =>
        band.offsets(r).foreach { (x, y) =>
          assert(abs(hypot(x, y) - 10.0) < 1e-9)
          val along = (x + y) / sqrt(2.0)
          assert(along >= band.near - 1e-9 && along <= band.far + 1e-9, s"$along outside ${band.near}..${band.far}")
        }
      }

  test("the bands' colours follow the bubble's diagonal gradient, oldest at the top left"):
    val bands = PointCloud.Band.across(
      radius,
      oldest = PeriodRamp.Colour.of(PeriodRamp.Stop(red = 0, green = 0, blue = 0)),
      newest = PeriodRamp.Colour.of(PeriodRamp.Stop(red = 200, green = 200, blue = 200))
    )
    val greys = bands.flatMap(band => PeriodRamp.Stop.read(band.colour.css).map(_.red))
    assertEquals(greys, greys.sorted)
    assert(greys.head > 0 && greys.last < 200)

  test("an event-only bubble spanning the ramp is its square over diagonal gradient bands that tile it"):
    val r = Viewport.Pixels.of(10)
    val bands = PointCloud.Band.across(
      r,
      oldest = PeriodRamp.Colour.of(PeriodRamp.Stop(red = 0, green = 0, blue = 0)),
      newest = PeriodRamp.Colour.of(PeriodRamp.Stop(red = 200, green = 200, blue = 200)),
      form = PointCloud.Band.Form.Square
    )
    val area = bands.map { band =>
      val corners = band.offsets(r)
      corners.foreach { (x, y) =>
        assert(abs(x) <= 10 + 1e-9 && abs(y) <= 10 + 1e-9)
        val along = (x + y) / sqrt(2.0)
        assert(along >= band.near - 1e-9 && along <= band.far + 1e-9)
      }
      corners.indices
        .map { index =>
          val (x1, y1) = corners(index)
          val (x2, y2) = corners((index + 1) % corners.size)
          x1 * y2 - x2 * y1
        }
        .sum
        .abs / 2
    }
    assert(abs(area.sum - 400.0) < 1e-6, area.toString)
    val greys = bands.flatMap(band => PeriodRamp.Stop.read(band.colour.css).map(_.red))
    assertEquals(greys, greys.sorted)
    val spanning = Vector(dated(0, (-100, -100)), dated(1, (100, 100)))
      .map(original => MapPoints(PointLayers.Kind.Events, original.at, original.properties))
    val features = PointCloud.grouped(spanning, view, radius).head.features(view, radius, Set.empty, palette)
    assertEquals(features.count(_.field("properties").field("band") != JsValue.Absent), PointCloud.Band.count)

  test("an event-only cluster keeps the event square"):
    val eventPoints =
      Vector.tabulate(3)(point).map(original => MapPoints(PointLayers.Kind.Events, original.at, original.properties))
    val cloud = PointCloud.grouped(eventPoints, view, radius).head
    val feature = cloud.features(view, radius, Set.empty, palette).head
    assertEquals(feature.field("properties").field("pointKind").asText, Some("events"))
    assertEquals(feature.field("properties").field("n").asNumber, Some(3.0))

  test("empty input has neither bubbles nor geometry"):
    assertEquals(PointCloud.grouped(Vector.empty, view, radius), Vector.empty)
    assertEquals(
      PointCloud.collection(Vector.empty, view, radius, Set.empty, palette).field("features").elements,
      Vector.empty
    )

  test("a marker crossing the antimeridian keeps a small continuous polygon"):
    val across = Viewport(
      Camera(Position.degrees(latitude = 0, longitude = 179.99), Zoom.level(5)),
      width = Viewport.Pixels.of(1000),
      height = Viewport.Pixels.of(700)
    )
    val marker = MapPoints(
      PointLayers.Kind.Findings,
      Position.degrees(latitude = 0, longitude = 179.999),
      JsValue.Record(Map.empty)
    )
    val cloud = PointCloud.grouped(Vector(marker), across, radius).head
    val ring =
      cloud
        .features(across, radius, Set.empty, palette)
        .head
        .field("geometry")
        .field("coordinates")
        .elements
        .head
        .elements
    val longitudes = ring.flatMap(_.elements.headOption.flatMap(_.asNumber))
    assert(longitudes.max - longitudes.min < 1)

  test("a finding of unstated certainty, or a cluster holding one, is outlined dashed, as master draws it"):
    def flagged(points: Vector[MapPoints]): Vector[Boolean] =
      PointCloud
        .grouped(points, view, radius)
        .head
        .features(view, radius, Set.empty, palette)
        .map(_.field("properties").field("unstated") == JsValue.Flag(flag = true))
    assertEquals(flagged(Vector(point(1))), Vector(true))
    assertEquals(flagged(Vector(dated(1, (-1200.0, -1100.0)))), Vector(false))
    assertEquals(flagged(Vector(dated(1, (-1200.0, -1200.0)), point(2))).headOption, Some(true))
    val event = MapPoints(PointLayers.Kind.Events, point(3).at, point(3).properties)
    assert(!PointCloud.unstated(Vector(event)))
    val flatPaint = PointCloud.Paint(
      opacity = PointCloud.Paint.Scalar(1.0),
      lineWidth = PointCloud.Paint.Scalar(1.0),
      countSize = PointCloud.Paint.Scalar(10.0)
    )
    val ids = PointCloud
      .layers(ink = MapColour("black"), halo = MapColour("white"), paint = flatPaint)
      .flatMap(_.field("id").asText)
    assert(ids.contains(PointCloud.dashed.name), ids.toString)
    val names = PointCloud
      .layers(ink = MapColour("black"), halo = MapColour("white"), paint = flatPaint)
      .filter(_.field("id").asText.contains("hm-points-name"))
    assertEquals(
      names.map(_.field("layout").field("text-transform")),
      Vector(PointCloud.regionally(regional = JsValue.Text("uppercase"), local = JsValue.Text("none")))
    )

  test("point opacity, outlines and count size come from typed CSS properties"):
    val element = document.createElement("div") match
      case node: HTMLElement => node
      case _                 => fail("not an HTML element")
    val paint = PointCloud.Paint(
      opacity = PointCloud.Paint.Scalar(0.85),
      lineWidth = PointCloud.Paint.Scalar(1.2),
      countSize = PointCloud.Paint.Scalar(12.0)
    )
    element.writeProperty(s"--${Token.PointOpacity.name}", paint.opacity)
    element.writeProperty(s"--${Token.PointOutlineWidth.name}", paint.lineWidth)
    element.writeProperty(s"--${Token.PointCountSize.name}", paint.countSize)
    assertEquals(PointCloud.Paint.read(element), Some(paint))

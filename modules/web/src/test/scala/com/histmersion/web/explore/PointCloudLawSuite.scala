package com.histmersion
package web.explore

import api.kernel.style.Token
import kernel.boundary.dom.DomValue.writeProperty
import web.kernel.map.{Camera, JsValue, Position, Viewport, Zoom}

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}
import org.scalajs.dom.{document, HTMLElement}

final class PointCloudLawSuite extends FunSuite:
  private val view = Viewport(
    Camera(Position.degrees(latitude = 40, longitude = 20), Zoom.level(5)),
    width = Viewport.Pixels.of(1000),
    height = Viewport.Pixels.of(700)
  )
  private val radius = Viewport.Pixels.of(8)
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
    val features = cloud.features(view, radius, Set(cloud.key))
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
      .features(view, radius, Set(cloud.key))
      .filter(_.field("geometry").field("type").asText.contains("Polygon"))
      .foreach { feature =>
        val ring = feature.field("geometry").field("coordinates").elements.head.elements
        assertEquals(ring.head, ring.last)
        assert(ring.flatMap(_.elements).forall(_.asNumber.exists(_.isFinite)))
      }

  test("an event-only cluster keeps the event square"):
    val eventPoints =
      Vector.tabulate(3)(point).map(original => MapPoints(PointLayers.Kind.Events, original.at, original.properties))
    val cloud = PointCloud.grouped(eventPoints, view, radius).head
    val feature = cloud.features(view, radius, Set.empty).head
    assertEquals(feature.field("properties").field("pointKind").asText, Some("events"))
    assertEquals(feature.field("properties").field("n").asNumber, Some(3.0))

  test("empty input has neither bubbles nor geometry"):
    assertEquals(PointCloud.grouped(Vector.empty, view, radius), Vector.empty)
    assertEquals(PointCloud.collection(Vector.empty, view, radius, Set.empty).field("features").elements, Vector.empty)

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
      cloud.features(across, radius, Set.empty).head.field("geometry").field("coordinates").elements.head.elements
    val longitudes = ring.flatMap(_.elements.headOption.flatMap(_.asNumber))
    assert(longitudes.max - longitudes.min < 1)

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

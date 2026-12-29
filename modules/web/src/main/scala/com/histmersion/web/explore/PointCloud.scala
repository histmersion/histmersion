package com.histmersion
package web.explore

import api.kernel.style.Token
import kernel.Newtype
import kernel.boundary.dom.DomValue
import web.kernel.map.{JsValue, MapColour, MapSurface, ScreenPoint, Viewport}

import io.github.iltotore.iron.constraint.any.Pure
import org.scalajs.dom.{window, Element}

import scala.math.{floor, log10, round, sin, Pi}

final case class PointCloud(members: Vector[MapPoints], centre: ScreenPoint) derives CanEqual:
  def key: MapPoints.Key = MapPoints.Key.read(members.map(_.key.text).sorted.mkString("|"))
  def count: MapPoints.Count = MapPoints.Count.of(members)
  def title: String = members match
    case Vector(one) => one.title
    case many        => s"${count.number} nearby (${many.map(_.kind.label).distinct.mkString(", ")})"

  def features(view: Viewport, radius: Viewport.Pixels, expanded: Set[MapPoints.Key]): Vector[JsValue] =
    if members.size > 1 && expanded.contains(key) then
      members.zip(ScreenPoint.ring(members.size, Viewport.Pixels.of(radius.inPixels * 2))).flatMap { (point, offset) =>
        val target = centre.shifted(offset)
        Vector(PointCloud.leg(view, from = centre, to = target), PointCloud.marker(point, view, target, radius))
      }
    else
      members match
        case Vector(one) => Vector(PointCloud.marker(one, view, centre, radius))
        case _           =>
          val kinds = members.map(_.kind).distinct
          val dates = members.flatMap(point =>
            Vector("periodStart", "periodEnd", "notBefore", "notAfter", "lo", "hi").flatMap(name =>
              point.properties.field(name).asNumber
            )
          )
          val point = MapPoints(
            if kinds == Vector(PointLayers.Kind.Events) then PointLayers.Kind.Events else PointLayers.Kind.Sites,
            view.unproject(centre),
            JsValue.record(
              "label" -> JsValue.Text(title),
              "clusterKey" -> JsValue.Text(key.text),
              "periodStart" -> dates.minOption.fold(JsValue.Absent)(JsValue.Number(_)),
              "periodEnd" -> dates.maxOption.fold(JsValue.Absent)(JsValue.Number(_)),
              "n" -> JsValue.Number(count.number.toDouble)
            )
          )
          Vector(
            PointCloud
              .shape(point, view, centre, PointCloud.bubbleRadius(radius, count))
              .updated("properties", point.feature.field("properties").updated("bubble", JsValue.Flag(flag = true)))
          )

object PointCloud:
  final case class Paint(opacity: Paint.Scalar, lineWidth: Paint.Scalar, countSize: Paint.Scalar) derives CanEqual

  object Paint:
    type Scalar = Scalar.T
    object Scalar extends Newtype[Double, Pure]:
      extension (scalar: Scalar)
        def number: JsValue = JsValue.Number(unwrap(scalar))
        def finite: Boolean = unwrap(scalar).isFinite

    def read(element: Element): Option[Paint] =
      def scalar(token: Token): Option[Scalar] = summon[DomValue[Scalar]]
        .read(window.getComputedStyle(element).getPropertyValue(s"--${token.name}").trim)
        .toOption
        .filter(_.finite)
      for
        opacity <- scalar(Token.PointOpacity)
        width <- scalar(Token.PointOutlineWidth)
        size <- scalar(Token.PointCountSize)
      yield Paint(opacity = opacity, lineWidth = width, countSize = size)

  val source: MapSurface.SourceId = MapSurface.SourceId("hm-points")
  val fill: MapSurface.LayerId = MapSurface.LayerId("hm-points-fill")
  val outline: MapSurface.LayerId = MapSurface.LayerId("hm-points-outline")

  def grouped(points: Vector[MapPoints], view: Viewport, radius: Viewport.Pixels): Vector[PointCloud] =
    val size = (radius.inPixels * 3).max(1.0)
    points.toList
      .groupBy { point =>
        val screen = view.project(point.at)
        (floor(screen.x.number / size).toLong, floor(screen.y.number / size).toLong)
      }
      .toVector
      .sortBy(_._1)
      .map { (_, members) =>
        val ordered = members.sortBy(_.key.text).toVector
        val projected = ordered.map(point => view.project(point.at))
        PointCloud(
          ordered,
          ScreenPoint.at(
            x = projected.map(_.x.number).sum / projected.size,
            y = projected.map(_.y.number).sum / projected.size
          )
        )
      }

  private def coordinates(view: Viewport, point: ScreenPoint): JsValue =
    val at = view.unproject(point)
    val longitude = at.longitude.inDegrees
    val centre = view.camera.centre.longitude.wrapped.inDegrees
    val nearest = longitude + 360 * round((centre - longitude) / 360)
    JsValue.listed(JsValue.Number(nearest), JsValue.Number(at.latitude.inDegrees))

  private def leg(view: Viewport, from: ScreenPoint, to: ScreenPoint): JsValue = JsValue.record(
    "type" -> JsValue.Text("Feature"),
    "properties" -> JsValue.record("leg" -> JsValue.Flag(flag = true)),
    "geometry" -> JsValue.record(
      "type" -> JsValue.Text("LineString"),
      "coordinates" -> JsValue.listed(coordinates(view, from), coordinates(view, to))
    )
  )

  def bubbleRadius(radius: Viewport.Pixels, count: MapPoints.Count): Viewport.Pixels =
    Viewport.Pixels.of(radius.inPixels * 1.1 + 4 * log10(count.number.max(1).toDouble))

  private def marker(point: MapPoints, view: Viewport, centre: ScreenPoint, radius: Viewport.Pixels): JsValue =
    val drawn = shape(point, view, centre, radius)
    drawn.updated(
      "properties",
      drawn.field("properties").updated("glyph", JsValue.Text(MarkerGlyph.of(point.kind, point.properties).name))
    )

  private def shape(point: MapPoints, view: Viewport, centre: ScreenPoint, radius: Viewport.Pixels): JsValue =
    val r = radius.inPixels.max(1.0)
    val offsets = point.kind match
      case PointLayers.Kind.Findings => Vector((0.0, -r), (r, 0.0), (0.0, r), (-r, 0.0))
      case PointLayers.Kind.Events   => Vector((-r, -r), (r, -r), (r, r), (-r, r))
      case PointLayers.Kind.Pictures => Vector((0.0, -r), (r, r), (-r, r))
      case PointLayers.Kind.Sites    =>
        ScreenPoint
          .ring(20, Viewport.Pixels.of(r * 2 * sin(Pi / 20)))
          .map(offset => (offset.x.number, offset.y.number))
    val ring = offsets.map((x, y) => coordinates(view, centre.shifted(ScreenPoint.at(x = x, y = y))))
    point.feature.updated(
      "geometry",
      JsValue.record(
        "type" -> JsValue.Text("Polygon"),
        "coordinates" -> JsValue.listed(JsValue.Listed(ring ++ ring.headOption))
      )
    )

  def collection(
      clouds: Vector[PointCloud],
      view: Viewport,
      radius: Viewport.Pixels,
      expanded: Set[MapPoints.Key]
  ): JsValue =
    JsValue.record(
      "type" -> JsValue.Text("FeatureCollection"),
      "features" -> JsValue.Listed(clouds.flatMap(_.features(view, radius, expanded)))
    )

  def layers(
      colour: MapColour,
      ink: MapColour,
      halo: MapColour,
      span: Regions,
      ramp: Vector[MapColour],
      paint: Paint
  ): Vector[JsValue] =
    Vector(
      JsValue.record(
        "id" -> JsValue.Text(fill.name),
        "source" -> JsValue.Text(source.name),
        "type" -> JsValue.Text("fill"),
        "filter" -> JsValue
          .listed(JsValue.Text("=="), JsValue.listed(JsValue.Text("geometry-type")), JsValue.Text("Polygon")),
        "paint" -> JsValue.record(
          "fill-color" -> JsValue.listed(
            JsValue.Text("case"),
            JsValue.listed(
              JsValue.Text("all"),
              JsValue.listed(JsValue.Text("has"), JsValue.Text("periodStart")),
              JsValue.listed(JsValue.Text("has"), JsValue.Text("periodEnd"))
            ),
            span.colour(ramp),
            colour.paint
          ),
          "fill-opacity" -> paint.opacity.number
        )
      ),
      JsValue.record(
        "id" -> JsValue.Text(outline.name),
        "source" -> JsValue.Text(source.name),
        "type" -> JsValue.Text("line"),
        "paint" -> JsValue.record(
          "line-color" -> JsValue.listed(
            JsValue.Text("case"),
            JsValue.listed(JsValue.Text("has"), JsValue.Text("leg")),
            ink.paint,
            halo.paint
          ),
          "line-width" -> paint.lineWidth.number
        )
      ),
      JsValue.record(
        "id" -> JsValue.Text("hm-points-glyph"),
        "source" -> JsValue.Text(source.name),
        "type" -> JsValue.Text("symbol"),
        "filter" -> JsValue.listed(JsValue.Text("has"), JsValue.Text("glyph")),
        "layout" -> JsValue.record(
          "icon-image" -> JsValue.listed(JsValue.Text("get"), JsValue.Text("glyph")),
          "icon-allow-overlap" -> JsValue.Flag(flag = true),
          "icon-ignore-placement" -> JsValue.Flag(flag = true)
        )
      ),
      JsValue.record(
        "id" -> JsValue.Text("hm-points-count"),
        "source" -> JsValue.Text(source.name),
        "type" -> JsValue.Text("symbol"),
        "filter" -> JsValue.listed(
          JsValue.Text(">"),
          JsValue.listed(
            JsValue.Text("to-number"),
            JsValue.listed(JsValue.Text("get"), JsValue.Text("n")),
            JsValue.Number(1)
          ),
          JsValue.Number(1)
        ),
        "layout" -> JsValue.record(
          "text-field" -> JsValue
            .listed(JsValue.Text("to-string"), JsValue.listed(JsValue.Text("get"), JsValue.Text("n"))),
          "text-font" -> JsValue.listed(JsValue.Text(StylePlan.labelFont)),
          "text-size" -> paint.countSize.number,
          "text-allow-overlap" -> JsValue.Flag(flag = true)
        ),
        "paint" -> JsValue.record("text-color" -> halo.paint)
      )
    )

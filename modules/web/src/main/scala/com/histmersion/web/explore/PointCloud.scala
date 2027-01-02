package com.histmersion
package web.explore

import api.kernel.style.Token
import kernel.Newtype
import kernel.boundary.dom.DomValue
import web.kernel.map.{JsValue, MapColour, MapSurface, ScreenPoint, Viewport}

import io.github.iltotore.iron.constraint.any.Pure
import org.scalajs.dom.{window, Element}

import scala.math.{acos, cos, floor, log10, round, sin, sqrt, Pi}

final case class PointCloud(members: Vector[MapPoints], centre: ScreenPoint) derives CanEqual:
  def key: MapPoints.Key = MapPoints.Key.read(members.map(_.key.text).sorted.mkString("|"))
  def count: MapPoints.Count = MapPoints.Count.of(members)
  def title: String = members match
    case Vector(one) => one.title
    case many        => s"${count.number} nearby (${many.map(_.kind.label).distinct.mkString(", ")})"

  def features(
      view: Viewport,
      radius: Viewport.Pixels,
      expanded: Set[MapPoints.Key],
      palette: MarkerPalette
  ): Vector[JsValue] =
    if members.size > 1 && expanded.contains(key) then
      members.zip(ScreenPoint.ring(members.size, Viewport.Pixels.of(radius.inPixels * 2))).flatMap { (point, offset) =>
        val target = centre.shifted(offset)
        Vector(
          PointCloud.leg(view, from = centre, to = target),
          PointCloud.outlined(
            PointCloud.filled(PointCloud.marker(point, view, target, radius), palette.single(point)),
            Vector(point)
          )
        )
      }
    else
      members match
        case Vector(one) =>
          Vector(
            PointCloud.outlined(
              PointCloud.filled(PointCloud.marker(one, view, centre, radius), palette.single(one)),
              members
            )
          )
        case _ =>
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
          val bubble = PointCloud.bubbleRadius(radius, count)
          val properties = point.feature.field("properties").updated("bubble", JsValue.Flag(flag = true))
          val drawn =
            PointCloud.outlined(
              PointCloud.shape(point, view, centre, bubble).updated("properties", properties),
              members
            )
          palette.ends(members) match
            case (oldest, newest) if oldest == newest => Vector(PointCloud.filled(drawn, oldest))
            case (oldest, newest)                     =>
              val shared = properties.updated("n", JsValue.Absent).updated("band", JsValue.Flag(flag = true))
              val form =
                if point.kind == PointLayers.Kind.Events then PointCloud.Band.Form.Square
                else PointCloud.Band.Form.Round
              PointCloud.filled(
                drawn.updated("properties", drawn.field("properties").updated("ring", JsValue.Flag(flag = true))),
                oldest
              ) +:
                PointCloud.Band
                  .across(bubble, oldest = oldest, newest = newest, form = form)
                  .map(band => band.feature(view, centre, bubble, shared))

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

  def print(r: Double): Vector[(Double, Double)] =
    val (wide, tall) = (r * 1.3, r * 0.95)
    Vector((-wide, -tall), (wide, -tall), (wide, tall), (-wide, tall))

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
      case PointLayers.Kind.Pictures => PointCloud.print(r)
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
      expanded: Set[MapPoints.Key],
      palette: MarkerPalette
  ): JsValue =
    JsValue.record(
      "type" -> JsValue.Text("FeatureCollection"),
      "features" -> JsValue.Listed(clouds.flatMap(_.features(view, radius, expanded, palette)))
    )

  final case class Band(near: Double, far: Double, colour: PeriodRamp.Colour, form: Band.Form = Band.Form.Round)
      derives CanEqual:
    def offsets(radius: Viewport.Pixels): Vector[(Double, Double)] =
      val r = radius.inPixels.max(1.0)
      form match
        case Band.Form.Round =>
          val diagonal = Pi / 4
          val wide = acos((near / r).max(-1.0).min(1.0))
          val narrow = acos((far / r).max(-1.0).min(1.0))
          def arc(from: Double, to: Double): Vector[(Double, Double)] =
            (0 to Band.steps).toVector.map { step =>
              val angle = from + (to - from) * step / Band.steps
              (r * cos(angle), r * sin(angle))
            }
          arc(diagonal + narrow, diagonal + wide) ++ arc(diagonal - wide, diagonal - narrow)
        case Band.Form.Square =>
          val square = Vector((-r, -r), (r, -r), (r, r), (-r, r))
          Band.clipped(Band.clipped(square, along => along - near), along => far - along)

    def feature(view: Viewport, centre: ScreenPoint, radius: Viewport.Pixels, properties: JsValue): JsValue =
      val ring =
        offsets(radius).map((x, y) => coordinates(view, centre.shifted(ScreenPoint.at(x = x, y = y))))
      JsValue.record(
        "type" -> JsValue.Text("Feature"),
        "properties" -> properties.updated("fill", JsValue.Text(colour.css)),
        "geometry" -> JsValue.record(
          "type" -> JsValue.Text("Polygon"),
          "coordinates" -> JsValue.listed(JsValue.Listed(ring ++ ring.headOption))
        )
      )

  object Band:
    val count: Int = 8
    val steps: Int = 6

    enum Form derives CanEqual:
      case Round, Square

    def across(
        radius: Viewport.Pixels,
        oldest: PeriodRamp.Colour,
        newest: PeriodRamp.Colour,
        form: Form = Form.Round
    ): Vector[Band] =
      val r = radius.inPixels.max(1.0)
      val reach = form match
        case Form.Round  => r
        case Form.Square => r * sqrt(2.0)
      val width = 2 * reach / count
      (0 until count).toVector.map { index =>
        val near = -reach + width * index
        val far = near + width
        Band(
          near = near,
          far = far,
          colour = blend(oldest = oldest, newest = newest, share = 0.5 + (near + far) / 2 / (2 * sqrt(2.0) * r)),
          form = form
        )
      }

    def clipped(polygon: Vector[(Double, Double)], inside: Double => Double): Vector[(Double, Double)] =
      def side(point: (Double, Double)): Double = inside((point._1 + point._2) / sqrt(2.0))
      polygon.indices.toVector.flatMap { index =>
        val current = polygon(index)
        val next = polygon((index + 1) % polygon.size)
        val (here, there) = (side(current), side(next))
        val crossing = Option.when((here >= 0) != (there >= 0)) {
          val t = here / (here - there)
          (current._1 + t * (next._1 - current._1), current._2 + t * (next._2 - current._2))
        }
        (if here >= 0 then Vector(current) else Vector.empty) ++ crossing.toVector
      }

    def blend(oldest: PeriodRamp.Colour, newest: PeriodRamp.Colour, share: Double): PeriodRamp.Colour =
      PeriodRamp.Stop
        .read(oldest.css)
        .zip(PeriodRamp.Stop.read(newest.css))
        .fold(oldest)((from, to) => PeriodRamp(Vector(from, to)).at(share).getOrElse(oldest))

  private def filled(feature: JsValue, colour: PeriodRamp.Colour): JsValue =
    feature.updated("properties", feature.field("properties").updated("fill", JsValue.Text(colour.css)))

  def unstated(points: Vector[MapPoints]): Boolean =
    val findings = points.filter(_.kind == PointLayers.Kind.Findings)
    findings.nonEmpty && Certainty.worst(findings.map(point => Certainty.read(point.properties))) == Certainty.Unstated

  private def outlined(feature: JsValue, points: Vector[MapPoints]): JsValue =
    if unstated(points) then
      feature.updated("properties", feature.field("properties").updated("unstated", JsValue.Flag(flag = true)))
    else feature

  val dashed: MapSurface.LayerId = MapSurface.LayerId("hm-points-outline-dashed")

  def faded: JsValue =
    JsValue.listed(
      JsValue.Text("coalesce"),
      JsValue.listed(JsValue.Text("get"), JsValue.Text("fade")),
      JsValue.Number(1)
    )

  def regionally(regional: JsValue, local: JsValue): JsValue =
    JsValue.listed(
      JsValue.Text("case"),
      JsValue.listed(JsValue.Text("has"), JsValue.Text("regional")),
      regional,
      local
    )

  def layers(ink: MapColour, halo: MapColour, paint: Paint): Vector[JsValue] =
    Vector(
      JsValue.record(
        "id" -> JsValue.Text(fill.name),
        "source" -> JsValue.Text(source.name),
        "type" -> JsValue.Text("fill"),
        "filter" -> JsValue.listed(
          JsValue.Text("all"),
          JsValue.listed(JsValue.Text("=="), JsValue.listed(JsValue.Text("geometry-type")), JsValue.Text("Polygon")),
          JsValue.listed(JsValue.Text("!"), JsValue.listed(JsValue.Text("has"), JsValue.Text("ring")))
        ),
        "paint" -> JsValue.record(
          "fill-color" -> JsValue.listed(JsValue.Text("get"), JsValue.Text("fill")),
          "fill-opacity" -> JsValue.listed(JsValue.Text("*"), paint.opacity.number, faded)
        )
      ),
      JsValue.record(
        "id" -> JsValue.Text(outline.name),
        "source" -> JsValue.Text(source.name),
        "type" -> JsValue.Text("line"),
        "filter" -> JsValue.listed(
          JsValue.Text("all"),
          JsValue.listed(JsValue.Text("!"), JsValue.listed(JsValue.Text("has"), JsValue.Text("band"))),
          JsValue.listed(JsValue.Text("!"), JsValue.listed(JsValue.Text("has"), JsValue.Text("unstated")))
        ),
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
        "id" -> JsValue.Text(dashed.name),
        "source" -> JsValue.Text(source.name),
        "type" -> JsValue.Text("line"),
        "filter" -> JsValue.listed(JsValue.Text("has"), JsValue.Text("unstated")),
        "paint" -> JsValue.record(
          "line-color" -> halo.paint,
          "line-width" -> paint.lineWidth.number,
          "line-dasharray" -> JsValue.listed(JsValue.Number(2), JsValue.Number(2))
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
        ),
        "paint" -> JsValue.record("icon-opacity" -> faded)
      ),
      JsValue.record(
        "id" -> JsValue.Text("hm-points-name"),
        "source" -> JsValue.Text(source.name),
        "type" -> JsValue.Text("symbol"),
        "filter" -> JsValue.listed(JsValue.Text("has"), JsValue.Text("named")),
        "layout" -> JsValue.record(
          "text-field" -> JsValue.listed(JsValue.Text("get"), JsValue.Text("label")),
          "text-font" -> JsValue.listed(JsValue.Text(StylePlan.labelFont)),
          "text-size" -> paint.countSize.number,
          "text-anchor" -> PointCloud.regionally(regional = JsValue.Text("center"), local = JsValue.Text("top")),
          "text-offset" -> PointCloud.regionally(
            regional = JsValue.listed(JsValue.Text("literal"), JsValue.listed(JsValue.Number(0), JsValue.Number(0))),
            local = JsValue.listed(JsValue.Text("literal"), JsValue.listed(JsValue.Number(0), JsValue.Number(1.2)))
          ),
          "text-transform" -> PointCloud.regionally(regional = JsValue.Text("uppercase"), local = JsValue.Text("none")),
          "text-letter-spacing" -> PointCloud.regionally(regional = JsValue.Number(0.08), local = JsValue.Number(0))
        ),
        "paint" -> JsValue.record(
          "text-color" -> ink.paint,
          "text-halo-color" -> halo.paint,
          "text-halo-width" -> paint.lineWidth.number,
          "text-opacity" -> faded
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

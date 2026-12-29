package com.histmersion
package web.library

import api.kernel.style.{Class, Token}
import web.explore.{BaseStyle, MapPrefs}
import web.kernel.map.{Camera, JsValue, MapColour, MapSurface, Position}
import web.kernel.markup.Classes

import com.raquo.laminar.api.L.*

final class MergeMap(style: BaseStyle, prefs: MapPrefs, start: Camera):
  def element(here: Option[String], bundle: Option[String]): HtmlElement =
    div(
      Classes.of(Class.MergeMap),
      onMountUnmountCallbackWithState(
        mount = context =>
          val host = context.thisNode.ref
          val shapes = Vector(MergeMap.Side.Here -> here, MergeMap.Side.Bundle -> bundle).collect {
            case (side, Some(text)) => side -> JsValue.parsed(text)
          }
          val screen = FindingsView.Screen(
            width = host.clientWidth.toDouble,
            height = host.clientHeight.toDouble,
            padding = ReadingPane.pixels(Token.FitPadding),
            deepest = ReadingPane.pixels(Token.FitMaxZoom)
          )
          val camera = FindingsView
            .camera(FindingsView(shapes.flatMap((_, geometry) => MergeMap.positions(geometry))), screen)
            .getOrElse(start)
          val mounted = MapSurface.mount(host, camera, style.deepest)
          style.restyle(mounted, style.chosen(prefs))
          shapes.foreach { (side, geometry) =>
            mounted.overlay(
              side.source,
              MergeMap.collection(geometry).toJs,
              MergeMap.layers(side, MapColour.of(side.colour, host))
            )
          }
          mounted
        ,
        unmount = (_, mounted) => mounted.foreach(_.remove())
      )
    )

object MergeMap:
  enum Side derives CanEqual:
    case Here, Bundle

    def name: String = this match
      case Here   => "merge-left"
      case Bundle => "merge-right"

    def source: MapSurface.SourceId = MapSurface.SourceId(name)

    def colour: Token = this match
      case Here   => Token.MergeLeft
      case Bundle => Token.MergeRight

  def positions(geometry: JsValue): Vector[Position] =
    geometry.field("type").asText match
      case Some("GeometryCollection") => geometry.field("geometries").elements.flatMap(positions)
      case Some("Feature")            => positions(geometry.field("geometry"))
      case Some("FeatureCollection")  => geometry.field("features").elements.flatMap(positions)
      case _                          => coordinates(geometry.field("coordinates"))

  private def coordinates(value: JsValue): Vector[Position] =
    value.elements match
      case Vector(longitude, latitude, _*) if longitude.asNumber.isDefined && latitude.asNumber.isDefined =>
        longitude.asNumber
          .zip(latitude.asNumber)
          .map((lon, lat) => Position.degrees(latitude = lat, longitude = lon))
          .toVector
      case items => items.flatMap(coordinates)

  def collection(geometry: JsValue): JsValue =
    val feature = geometry.field("type").asText match
      case Some("Feature" | "FeatureCollection") => geometry
      case _                                     =>
        JsValue.record(
          "type" -> JsValue.Text("Feature"),
          "properties" -> JsValue.Record(Map.empty),
          "geometry" -> geometry
        )
    feature.field("type").asText match
      case Some("FeatureCollection") => feature
      case _ => JsValue.record("type" -> JsValue.Text("FeatureCollection"), "features" -> JsValue.listed(feature))

  def layers(side: Side, ink: MapColour): Vector[JsValue] =
    Vector(
      JsValue.record(
        "id" -> JsValue.Text(s"${side.name}-fill"),
        "type" -> JsValue.Text("fill"),
        "source" -> JsValue.Text(side.name),
        "paint" -> JsValue.record("fill-color" -> ink.paint, "fill-opacity" -> JsValue.Number(0.15))
      ),
      JsValue.record(
        "id" -> JsValue.Text(s"${side.name}-line"),
        "type" -> JsValue.Text("line"),
        "source" -> JsValue.Text(side.name),
        "paint" -> JsValue.record(
          "line-color" -> ink.paint,
          "line-width" -> JsValue.Number(2.0),
          "line-opacity" -> JsValue.Number(0.9)
        )
      ),
      JsValue.record(
        "id" -> JsValue.Text(s"${side.name}-point"),
        "type" -> JsValue.Text("circle"),
        "source" -> JsValue.Text(side.name),
        "filter" -> JsValue.listed(
          JsValue.Text("=="),
          JsValue.listed(JsValue.Text("geometry-type")),
          JsValue.Text("Point")
        ),
        "paint" -> JsValue.record("circle-color" -> ink.paint, "circle-radius" -> JsValue.Number(7.0))
      )
    )

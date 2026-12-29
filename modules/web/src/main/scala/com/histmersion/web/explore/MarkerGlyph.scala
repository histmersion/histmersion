package com.histmersion
package web.explore

import web.kernel.map.{JsValue, MapSurface}

enum MarkerGlyph(val paths: Vector[String]) derives CanEqual:
  case Book
      extends MarkerGlyph(
        Vector("M4 19.5v-15A2.5 2.5 0 0 1 6.5 2H19a1 1 0 0 1 1 1v18a1 1 0 0 1-1 1H6.5a1 1 0 0 1 0-5H20")
      )
  case BookOpen
      extends MarkerGlyph(
        Vector(
          "M12 7v14",
          "M3 18a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1h5a4 4 0 0 1 4 4 4 4 0 0 1 4-4h5a1 1 0 0 1 1 1v13a1 1 0 0 1-1 1h-6a3 3 0 0 0-3 3 3 3 0 0 0-3-3z"
        )
      )
  case FileText
      extends MarkerGlyph(
        Vector(
          "M15 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V7Z",
          "M14 2v4a2 2 0 0 0 2 2h4",
          "M10 9H8",
          "M16 13H8",
          "M16 17H8"
        )
      )
  case GraduationCap
      extends MarkerGlyph(
        Vector(
          "M21.42 10.922a1 1 0 0 0-.019-1.838L12.83 5.18a2 2 0 0 0-1.66 0L2.6 9.08a1 1 0 0 0 0 1.832l8.57 3.908a2 2 0 0 0 1.66 0z",
          "M22 10v6",
          "M6 12.5V16a6 3 0 0 0 12 0v-3.5"
        )
      )
  case Database
      extends MarkerGlyph(
        Vector("M3 5a9 3 0 1 0 18 0a9 3 0 1 0-18 0", "M3 5V19A9 3 0 0 0 21 19V5", "M3 12A9 3 0 0 0 21 12")
      )
  case Unknown extends MarkerGlyph(Vector("M12 4.5v10", "M12 19.5h.01"))
  case Event extends MarkerGlyph(Vector("M13 3l-7 10h5l-1 8 7-10h-5z"))
  case Picture
      extends MarkerGlyph(
        Vector("M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z", "m21 15-5-5L5 21")
      )
  case Site
      extends MarkerGlyph(
        Vector(
          "M20 10c0 4.993-5.539 10.193-7.399 11.799a1 1 0 0 1-1.202 0C9.539 20.193 4 14.993 4 10a8 8 0 0 1 16 0",
          "M12 7a3 3 0 1 1 0 6 3 3 0 0 1 0-6z"
        )
      )

  def name: String = s"hm-glyph-$ordinal"

  def drawn: MapSurface.Glyph = MapSurface.Glyph(name, paths)

object MarkerGlyph:
  def of(kind: PointLayers.Kind, properties: JsValue): MarkerGlyph = kind match
    case PointLayers.Kind.Findings => sourceKind(properties.field("sourceKind").asText)
    case PointLayers.Kind.Events   => Event
    case PointLayers.Kind.Pictures => Picture
    case PointLayers.Kind.Sites    => Site

  def sourceKind(written: Option[String]): MarkerGlyph = written.map(_.trim) match
    case Some("book")    => Book
    case Some("chapter") => BookOpen
    case Some("paper")   => FileText
    case Some("thesis")  => GraduationCap
    case Some("dataset") => Database
    case Some(_) | None  => Unknown

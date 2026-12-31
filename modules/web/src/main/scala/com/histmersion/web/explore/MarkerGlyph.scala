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
  case Image
      extends MarkerGlyph(
        Vector(
          "M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z",
          "M7 9a2 2 0 1 0 4 0a2 2 0 1 0-4 0",
          "m21 15-3.086-3.086a2 2 0 0 0-2.828 0L6 21"
        )
      )
  case Site
      extends MarkerGlyph(
        Vector(
          "M20 10c0 4.993-5.539 10.193-7.399 11.799a1 1 0 0 1-1.202 0C9.539 20.193 4 14.993 4 10a8 8 0 0 1 16 0",
          "M9 10a3 3 0 1 0 6 0a3 3 0 1 0-6 0"
        )
      )
  case Building
      extends MarkerGlyph(
        Vector(
          "M6 22V4a2 2 0 0 1 2-2h8a2 2 0 0 1 2 2v18Z",
          "M6 12H4a2 2 0 0 0-2 2v6a2 2 0 0 0 2 2h2",
          "M18 9h2a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2h-2",
          "M10 6h4",
          "M10 10h4",
          "M10 14h4",
          "M10 18h4"
        )
      )
  case House
      extends MarkerGlyph(
        Vector(
          "M15 21v-8a1 1 0 0 0-1-1h-4a1 1 0 0 0-1 1v8",
          "M3 10a2 2 0 0 1 .709-1.528l7-5.999a2 2 0 0 1 2.582 0l7 5.999A2 2 0 0 1 21 10v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"
        )
      )
  case Castle
      extends MarkerGlyph(
        Vector(
          "M22 20v-9H2v9a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2Z",
          "M18 11V4H6v7",
          "M15 22v-4a3 3 0 0 0-3-3a3 3 0 0 0-3 3v4",
          "M22 11V9",
          "M2 11V9",
          "M6 4V2",
          "M18 4V2",
          "M10 4V2",
          "M14 4V2"
        )
      )
  case Landmark
      extends MarkerGlyph(
        Vector("M3 22L21 22", "M6 18L6 11", "M10 18L10 11", "M14 18L14 11", "M18 18L18 11", "M12 2L20 7L4 7z")
      )
  case Pyramid
      extends MarkerGlyph(
        Vector(
          "M2.5 16.88a1 1 0 0 1-.32-1.43l9-13.02a1 1 0 0 1 1.64 0l9 13.01a1 1 0 0 1-.32 1.44l-8.51 4.86a2 2 0 0 1-1.98 0Z",
          "M12 2v20"
        )
      )
  case Pickaxe
      extends MarkerGlyph(
        Vector(
          "M14.531 12.469 6.619 20.38a1 1 0 1 1-3-3l7.912-7.912",
          "M15.686 4.314A12.5 12.5 0 0 0 5.461 2.958 1 1 0 0 0 5.58 4.71a22 22 0 0 1 6.318 3.393",
          "M17.7 3.7a1 1 0 0 0-1.4 0l-4.6 4.6a1 1 0 0 0 0 1.4l2.6 2.6a1 1 0 0 0 1.4 0l4.6-4.6a1 1 0 0 0 0-1.4z",
          "M19.686 8.314a12.501 12.501 0 0 1 1.356 10.225 1 1 0 0 1-1.751-.119 22 22 0 0 0-3.393-6.319"
        )
      )
  case Anchor extends MarkerGlyph(Vector("M12 22V8", "M5 12H2a10 10 0 0 0 20 0h-3", "M9 5a3 3 0 1 0 6 0a3 3 0 1 0-6 0"))
  case Route
      extends MarkerGlyph(
        Vector(
          "M3 19a3 3 0 1 0 6 0a3 3 0 1 0-6 0",
          "M9 19h8.5a3.5 3.5 0 0 0 0-7h-11a3.5 3.5 0 0 1 0-7H15",
          "M15 5a3 3 0 1 0 6 0a3 3 0 1 0-6 0"
        )
      )
  case Waves
      extends MarkerGlyph(
        Vector(
          "M2 6c.6.5 1.2 1 2.5 1C7 7 7 5 9.5 5c2.6 0 2.4 2 5 2 2.5 0 2.5-2 5-2 1.3 0 1.9.5 2.5 1",
          "M2 12c.6.5 1.2 1 2.5 1 2.5 0 2.5-2 5-2 2.6 0 2.4 2 5 2 2.5 0 2.5-2 5-2 1.3 0 1.9.5 2.5 1",
          "M2 18c.6.5 1.2 1 2.5 1 2.5 0 2.5-2 5-2 2.6 0 2.4 2 5 2 2.5 0 2.5-2 5-2 1.3 0 1.9.5 2.5 1"
        )
      )
  case Droplets
      extends MarkerGlyph(
        Vector(
          "M7 16.3c2.2 0 4-1.83 4-4.05 0-1.16-.57-2.26-1.71-3.19S7.29 6.75 7 5.3c-.29 1.45-1.14 2.84-2.29 3.76S3 11.1 3 12.25c0 2.22 1.8 4.05 4 4.05z",
          "M12.56 6.6A10.97 10.97 0 0 0 14 3.02c.5 2.5 2 4.9 4 6.5s3 3.5 3 5.5a6.98 6.98 0 0 1-11.91 4.97"
        )
      )
  case Shield
      extends MarkerGlyph(
        Vector(
          "M20 13c0 5-3.5 7.5-7.66 8.95a1 1 0 0 1-.67-.01C7.5 20.5 4 18 4 13V6a1 1 0 0 1 1-1c2 0 4.5-1.2 6.24-2.72a1.17 1.17 0 0 1 1.52 0C14.51 3.81 17 5 19 5a1 1 0 0 1 1 1z"
        )
      )
  case Mask
      extends MarkerGlyph(
        Vector(
          "M2 12a5 5 0 0 0 5 5 8 8 0 0 1 5 2 8 8 0 0 1 5-2 5 5 0 0 0 5-5V7h-5a8 8 0 0 0-5 2 8 8 0 0 0-5-2H2Z",
          "M6 11c1.5 0 3 .5 3 2-2 0-3 0-3-2Z",
          "M18 11c-1.5 0-3 .5-3 2 2 0 3 0 3-2Z"
        )
      )
  case Shovel
      extends MarkerGlyph(
        Vector(
          "M2 22v-5l5-5 5 5-5 5z",
          "M9.5 14.5 16 8",
          "m17 2 5 5-.5.5a3.53 3.53 0 0 1-5 0s0 0 0 0a3.53 3.53 0 0 1 0-5L17 2"
        )
      )
  case DoorOpen
      extends MarkerGlyph(
        Vector(
          "M13 4h3a2 2 0 0 1 2 2v14",
          "M2 20h3",
          "M13 20h9",
          "M10 12v.01",
          "M13 4.562v16.157a1 1 0 0 1-1.242.97L5 20V5.562a2 2 0 0 1 1.515-1.94l4-1A2 2 0 0 1 13 4.561Z"
        )
      )
  case Crown
      extends MarkerGlyph(
        Vector(
          "M11.562 3.266a.5.5 0 0 1 .876 0L15.39 8.87a1 1 0 0 0 1.516.294L21.183 5.5a.5.5 0 0 1 .798.519l-2.834 10.246a1 1 0 0 1-.956.734H5.81a1 1 0 0 1-.957-.734L2.02 6.02a.5.5 0 0 1 .798-.519l4.276 3.664a1 1 0 0 0 1.516-.294z",
          "M5 21h14"
        )
      )
  case Milestone
      extends MarkerGlyph(
        Vector(
          "M12 13v8",
          "M12 3v3",
          "M4 6a1 1 0 0 0-1 1v5a1 1 0 0 0 1 1h13a2 2 0 0 0 1.152-.365l3.424-2.317a1 1 0 0 0 0-1.635l-3.424-2.318A2 2 0 0 0 17 6z"
        )
      )
  case Ship
      extends MarkerGlyph(
        Vector(
          "M2 21c.6.5 1.2 1 2.5 1 2.5 0 2.5-2 5-2 1.3 0 1.9.5 2.5 1 .6.5 1.2 1 2.5 1 2.5 0 2.5-2 5-2 1.3 0 1.9.5 2.5 1",
          "M19.38 20A11.6 11.6 0 0 0 21 14l-9-4-9 4c0 2.9.94 5.34 2.81 7.76",
          "M19 13V7a2 2 0 0 0-2-2H7a2 2 0 0 0-2 2v6",
          "M12 10v4",
          "M12 2v3"
        )
      )
  case Mountain extends MarkerGlyph(Vector("m8 3 4 8 5-5 5 15H2L8 3z"))
  case Activity
      extends MarkerGlyph(
        Vector(
          "M22 12h-2.48a2 2 0 0 0-1.93 1.46l-2.35 8.36a.25.25 0 0 1-.48 0L9.24 2.18a.25.25 0 0 0-.48 0l-2.35 8.36A2 2 0 0 1 4.49 12H2"
        )
      )
  case Sun
      extends MarkerGlyph(
        Vector(
          "M8 12a4 4 0 1 0 8 0a4 4 0 1 0-8 0",
          "M12 2v2",
          "M12 20v2",
          "m4.93 4.93 1.41 1.41",
          "m17.66 17.66 1.41 1.41",
          "M2 12h2",
          "M20 12h2",
          "m6.34 17.66-1.41 1.41",
          "m19.07 4.93-1.41 1.41"
        )
      )
  case Thermometer extends MarkerGlyph(Vector("M14 4v10.54a4 4 0 1 1-4 0V4a2 2 0 0 1 4 0Z"))
  case Skull
      extends MarkerGlyph(
        Vector(
          "m12.5 17-.5-1-.5 1h1z",
          "M15 22a1 1 0 0 0 1-1v-1a2 2 0 0 0 1.56-3.25 8 8 0 1 0-11.12 0A2 2 0 0 0 8 20v1a1 1 0 0 0 1 1z",
          "M14 12a1 1 0 1 0 2 0a1 1 0 1 0-2 0",
          "M8 12a1 1 0 1 0 2 0a1 1 0 1 0-2 0"
        )
      )
  case Wheat
      extends MarkerGlyph(
        Vector(
          "M2 22 16 8",
          "M3.47 12.53 5 11l1.53 1.53a3.5 3.5 0 0 1 0 4.94L5 19l-1.53-1.53a3.5 3.5 0 0 1 0-4.94Z",
          "M7.47 8.53 9 7l1.53 1.53a3.5 3.5 0 0 1 0 4.94L9 15l-1.53-1.53a3.5 3.5 0 0 1 0-4.94Z",
          "M11.47 4.53 13 3l1.53 1.53a3.5 3.5 0 0 1 0 4.94L13 11l-1.53-1.53a3.5 3.5 0 0 1 0-4.94Z",
          "M20 2h2v2a4 4 0 0 1-4 4h-2V6a4 4 0 0 1 4-4Z",
          "M11.47 17.47 13 19l-1.53 1.53a3.5 3.5 0 0 1-4.94 0L5 19l1.53-1.53a3.5 3.5 0 0 1 4.94 0Z",
          "M15.47 13.47 17 15l-1.53 1.53a3.5 3.5 0 0 1-4.94 0L9 15l1.53-1.53a3.5 3.5 0 0 1 4.94 0Z",
          "M19.47 9.47 21 11l-1.53 1.53a3.5 3.5 0 0 1-4.94 0L13 11l1.53-1.53a3.5 3.5 0 0 1 4.94 0Z"
        )
      )
  case CloudLightning
      extends MarkerGlyph(Vector("M6 16.326A7 7 0 1 1 15.71 8h1.79a4.5 4.5 0 0 1 .5 8.973", "m13 12-3 5h4l-3 5"))
  case Swords
      extends MarkerGlyph(
        Vector(
          "M14.5 17.5L3 6L3 3L6 3L17.5 14.5",
          "M13 19L19 13",
          "M16 16L20 20",
          "M19 21L21 19",
          "M14.5 6.5L18 3L21 3L21 6L17.5 9.5",
          "M5 14L9 18",
          "M7 17L4 20",
          "M3 19L5 21"
        )
      )
  case Sailboat
      extends MarkerGlyph(Vector("M22 18H2a4 4 0 0 0 4 4h12a4 4 0 0 0 4-4Z", "M21 14 10 2 3 14h18Z", "M10 2v16"))
  case Megaphone extends MarkerGlyph(Vector("m3 11 18-5v12L3 14v-3z", "M11.6 16.8a3 3 0 1 1-5.8-1.6"))
  case Scroll
      extends MarkerGlyph(
        Vector(
          "M19 17V5a2 2 0 0 0-2-2H4",
          "M8 21h12a2 2 0 0 0 2-2v-1a1 1 0 0 0-1-1H11a1 1 0 0 0-1 1v1a2 2 0 1 1-4 0V5a2 2 0 1 0-4 0v2a1 1 0 0 0 1 1h3"
        )
      )
  case TrendingDown extends MarkerGlyph(Vector("M22 17L13.5 8.5L8.5 13.5L2 7", "M16 17L22 17L22 11"))
  case Flame
      extends MarkerGlyph(
        Vector(
          "M8.5 14.5A2.5 2.5 0 0 0 11 12c0-1.38-.5-2-1-3-1.072-2.143-.224-4.054 2-6 .5 2.5 2 4.9 4 6.5 2 1.6 3 3.5 3 5.5a7 7 0 1 1-14 0c0-1.153.433-2.294 1-3a2.5 2.5 0 0 0 2.5 2.5z"
        )
      )
  case Footprints
      extends MarkerGlyph(
        Vector(
          "M4 16v-2.38C4 11.5 2.97 10.5 3 8c.03-2.72 1.49-6 4.5-6C9.37 2 10 3.8 10 5.5c0 3.11-2 5.66-2 8.68V16a2 2 0 1 1-4 0Z",
          "M20 20v-2.38c0-2.12 1.03-3.12 1-5.62-.03-2.72-1.49-6-4.5-6C14.63 6 14 7.8 14 9.5c0 3.11 2 5.66 2 8.68V20a2 2 0 1 0 4 0Z",
          "M16 17h4",
          "M4 13h4"
        )
      )
  case ArrowRight extends MarkerGlyph(Vector("M6 9h6V5l7 7-7 7v-4H6V9z"))
  case Lightbulb
      extends MarkerGlyph(
        Vector(
          "M15 14c.2-1 .7-1.7 1.5-2.5 1-.9 1.5-2.2 1.5-3.5A6 6 0 0 0 6 8c0 1 .2 2.2 1.5 3.5.7.7 1.3 1.5 1.5 2.5",
          "M9 18h6",
          "M10 22h4"
        )
      )
  case Sparkles
      extends MarkerGlyph(
        Vector(
          "M9.937 15.5A2 2 0 0 0 8.5 14.063l-6.135-1.582a.5.5 0 0 1 0-.962L8.5 9.936A2 2 0 0 0 9.937 8.5l1.582-6.135a.5.5 0 0 1 .963 0L14.063 8.5A2 2 0 0 0 15.5 9.937l6.135 1.581a.5.5 0 0 1 0 .964L15.5 14.063a2 2 0 0 0-1.437 1.437l-1.582 6.135a.5.5 0 0 1-.963 0z",
          "M20 3v4",
          "M22 5h-4",
          "M4 17v2",
          "M5 18H3"
        )
      )
  case Hourglass
      extends MarkerGlyph(
        Vector(
          "M5 22h14",
          "M5 2h14",
          "M17 22v-4.172a2 2 0 0 0-.586-1.414L12 12l-4.414 4.414A2 2 0 0 0 7 17.828V22",
          "M7 2v4.172a2 2 0 0 0 .586 1.414L12 12l4.414-4.414A2 2 0 0 0 17 6.172V2"
        )
      )
  case Hammer
      extends MarkerGlyph(
        Vector(
          "m15 12-8.373 8.373a1 1 0 1 1-3-3L12 9",
          "m18 15 4-4",
          "m21.5 11.5-1.914-1.914A2 2 0 0 1 19 8.172V7l-2.26-2.26a6 6 0 0 0-4.202-1.756L9 2.96l.92.82A6.18 6.18 0 0 1 12 8.4V10l2 2h1.172a2 2 0 0 1 1.414.586L18.5 14.5"
        )
      )
  case Flag extends MarkerGlyph(Vector("M4 15s1-1 4-1 5 2 8 2 4-1 4-1V3s-1 1-4 1-5-2-8-2-4 1-4 1z", "M4 22L4 15"))
  case CircleDot
      extends MarkerGlyph(Vector("M2 12a10 10 0 1 0 20 0a10 10 0 1 0-20 0", "M11 12a1 1 0 1 0 2 0a1 1 0 1 0-2 0"))

  def name: String = s"hm-glyph-$ordinal"

  def drawn: MapSurface.Glyph = MapSurface.Glyph(name, paths)

object MarkerGlyph:
  def of(kind: PointLayers.Kind, properties: JsValue): MarkerGlyph = kind match
    case PointLayers.Kind.Findings => sourceKind(properties.field("sourceKind").asText)
    case PointLayers.Kind.Events   => EventKind.of(properties.field("kind").asText).glyph
    case PointLayers.Kind.Pictures => Image
    case PointLayers.Kind.Sites    => site(properties.field("siteType").asText)

  def site(written: Option[String]): MarkerGlyph =
    written.flatMap(PointLayers.Word.read).flatMap(SiteKind.read).fold(Unknown)(_.glyph)

  def sourceKind(written: Option[String]): MarkerGlyph = written.map(_.trim) match
    case Some("book")    => Book
    case Some("chapter") => BookOpen
    case Some("paper")   => FileText
    case Some("thesis")  => GraduationCap
    case Some("dataset") => Database
    case Some(_) | None  => Unknown

package com.histmersion
package web.explore

import api.catalogue.maptiles.MapTilesOperations
import kernel.Newtype
import web.kernel.map.JsValue
import web.kernel.route.Hashed

import io.github.iltotore.iron.constraint.any.Pure

final case class PointLayers(hidden: Set[PointLayers.Kind], filters: Map[PointLayers.Field, PointLayers.Word])
    derives CanEqual:
  def visible(kind: PointLayers.Kind): Boolean = !hidden.contains(kind)

  def toggle(kind: PointLayers.Kind): PointLayers =
    PointLayers(if hidden.contains(kind) then hidden - kind else hidden + kind, filters)

  def selecting(field: PointLayers.Field, word: Option[PointLayers.Word]): PointLayers =
    PointLayers(hidden, word.fold(filters - field)(value => filters.updated(field, value)))

  def accepts(kind: PointLayers.Kind, properties: JsValue): Boolean =
    visible(kind) && (properties.field("n").asNumber.exists(_ > 1) || PointLayers.Field.values
      .filter(_.kind == kind)
      .forall { field =>
        filters
          .get(field)
          .forall(word =>
            (field == PointLayers.Field.EventKind && Set("natural", "human").contains(word.text)) ||
              properties.field(field.property).asText.contains(word.text)
          )
      })

object PointLayers:
  enum Kind(val wire: String, val label: String, val shape: String, val tile: Option[MapTilesOperations.Layer])
      derives CanEqual:
    case Findings extends Kind(wire = "findings", label = "Sources", shape = "◆", tile = None)
    case Sites
        extends Kind(wire = "sites", label = "Sites", shape = "●", tile = Some(MapTilesOperations.Layer("sites")))
    case Events
        extends Kind(wire = "events", label = "Events", shape = "■", tile = Some(MapTilesOperations.Layer("events")))
    case Pictures
        extends Kind(wire = "media", label = "Pictures", shape = "▲", tile = Some(MapTilesOperations.Layer("media")))

  enum Field(val kind: Kind, val wire: String, val property: String, val label: String) derives CanEqual:
    case SourceKind extends Field(Kind.Findings, "sourceKind", "sourceKind", "Source kind")
    case SiteType extends Field(Kind.Sites, "siteType", "siteType", "Site type")
    case EventKind extends Field(Kind.Events, "eventKind", "kind", "Event kind")
    case EventTier extends Field(Kind.Events, "eventTier", "tier", "Event tier")
    case MediaKind extends Field(Kind.Pictures, "mediaKind", "kind", "Picture kind")
    case Provider extends Field(Kind.Pictures, "provider", "provider", "Picture provider")
    case License extends Field(Kind.Pictures, "license", "license", "Picture license")

  type Word = Word.T
  object Word extends Newtype[String, Pure]:
    def read(text: String): Option[Word] = Option.when(text.trim.nonEmpty)(carry(text.trim))
    extension (word: Word) def text: String = unwrap(word)

  def defaults: PointLayers = PointLayers(Set(Kind.Sites, Kind.Events, Kind.Pictures), Map.empty)

  def entries(layers: PointLayers): Vector[Hashed.Entry] =
    Kind.values.toVector.filter(kind => layers.visible(kind) != defaults.visible(kind)).map { kind =>
      Hashed.Entry(key = s"layer.${kind.wire}", text = if layers.visible(kind) then "shown" else "hidden")
    } ++ Field.values.toVector.flatMap(field =>
      layers.filters.get(field).map(word => Hashed.Entry(key = s"layer.${field.wire}", text = word.text))
    )

  def read(entries: Vector[Hashed.Entry]): PointLayers =
    val hidden = Kind.values.filter { kind =>
      entries.find(_.key == s"layer.${kind.wire}").map(_.text) match
        case Some("shown")  => false
        case Some("hidden") => true
        case _              => !defaults.visible(kind)
    }.toSet
    val filters = Field.values.toVector
      .flatMap(field =>
        entries
          .filter(_.key == s"layer.${field.wire}")
          .flatMap(entry => Word.read(entry.text))
          .headOption
          .map(field -> _)
      )
      .toMap
    PointLayers(hidden, filters)

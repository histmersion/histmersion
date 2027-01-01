package com.histmersion
package web.explore

import api.catalogue.maptiles.MapTilesOperations
import api.catalogue.places.PlacesOperations
import kernel.Newtype
import web.kernel.map.JsValue
import web.kernel.route.Hashed

import io.github.iltotore.iron.constraint.any.Pure

final case class PointLayers(
    hidden: Set[PointLayers.Kind],
    filters: Map[PointLayers.Field, PointLayers.Word],
    undated: Set[PointLayers.Kind] = Set.empty,
    overlays: Set[PointLayers.Overlay] = Set.empty,
    states: PointLayers.States = PointLayers.States.Mid
) derives CanEqual:
  def visible(kind: PointLayers.Kind): Boolean = !hidden.contains(kind)

  def overlaid(overlay: PointLayers.Overlay): Boolean = overlays.contains(overlay)

  def on: Int = PointLayers.Kind.values.count(visible) + overlays.size

  def toggle(kind: PointLayers.Kind): PointLayers =
    PointLayers(
      hidden = if hidden.contains(kind) then hidden - kind else hidden + kind,
      filters = filters,
      undated = undated,
      overlays = overlays,
      states = states
    )

  def toggleOverlay(overlay: PointLayers.Overlay): PointLayers =
    PointLayers(
      hidden = hidden,
      filters = filters,
      undated = undated,
      overlays = if overlays.contains(overlay) then overlays - overlay else overlays + overlay,
      states = states
    )

  def picking(shown: PointLayers.States): PointLayers =
    PointLayers(hidden = hidden, filters = filters, undated = undated, overlays = overlays, states = shown)

  def selecting(field: PointLayers.Field, word: Option[PointLayers.Word]): PointLayers =
    PointLayers(
      hidden = hidden,
      filters = word.fold(filters - field)(value => filters.updated(field, value)),
      undated = undated,
      overlays = overlays,
      states = states
    )

  def dating(kind: PointLayers.Kind, shown: PointLayers.Undated): PointLayers =
    val asked = shown == PointLayers.Undated.Shown && kind.undatable
    PointLayers(
      hidden = hidden,
      filters = filters,
      undated = if asked then undated + kind else undated - kind,
      overlays = overlays,
      states = states
    )

  def undatedShown(kind: PointLayers.Kind, view: PointLayers.View): Boolean =
    view == PointLayers.View.Timeless && visible(kind) && undated.contains(kind)

  def accepts(kind: PointLayers.Kind, properties: JsValue): Boolean =
    visible(kind) && (properties.field("n").asNumber.exists(_ > 1) || PointLayers.Field.values
      .filter(_.kind == kind)
      .forall { field =>
        filters
          .get(field)
          .forall(word =>
            if field == PointLayers.Field.EventKind then PointLayers.kindAccepts(word, properties.field(field.property))
            else properties.field(field.property).asText.contains(word.text)
          )
      })

object PointLayers:
  def kindAccepts(word: Word, kind: JsValue): Boolean =
    EventKind.Group.values.exists(_.wire == word.text) ||
      EventKind.read(word.text).fold(kind.asText.contains(word.text))(chosen => EventKind.of(kind.asText) == chosen)

  enum Undated derives CanEqual:
    case Shown
    case Hidden

  enum View derives CanEqual:
    case Period
    case Timeless

  object View:
    def of(filter: Filter): View = if filter.from.isDefined || filter.to.isDefined then Period else Timeless

  enum Kind(val wire: String, val label: String, val shape: String, val tile: Option[MapTilesOperations.Layer])
      derives CanEqual:
    def undatable: Boolean = this match
      case Kind.Sites | Kind.Events      => true
      case Kind.Findings | Kind.Pictures => false

    case Findings extends Kind(wire = "findings", label = "Sources", shape = "◆", tile = None)
    case Sites
        extends Kind(wire = "sites", label = "Sites", shape = "●", tile = Some(MapTilesOperations.Layer("sites")))
    case Events
        extends Kind(wire = "events", label = "Events", shape = "■", tile = Some(MapTilesOperations.Layer("events")))
    case Pictures
        extends Kind(wire = "media", label = "Pictures", shape = "▬", tile = Some(MapTilesOperations.Layer("media")))

  enum Field(val kind: Kind, val wire: String, val property: String, val label: String) derives CanEqual:
    case SiteType extends Field(Kind.Sites, "siteType", "siteType", "Site type")
    case EventKind extends Field(Kind.Events, "eventKind", "kind", "Event kind")
    case EventTier extends Field(Kind.Events, "eventTier", "tier", "Tier")
    case Provider extends Field(Kind.Pictures, "provider", "provider", "Provider")
    case License extends Field(Kind.Pictures, "license", "license", "Licence")

  enum Tier(val label: String, val hint: String) derives CanEqual:
    case Attested
        extends Tier(
          "attested by a source",
          "Events a source in the corpus attests: its own record, or an attestation linked to it."
        )
    case Catalogue
        extends Tier(
          "catalogue only",
          "Events only an external catalogue knows; no source in the corpus attests them yet."
        )

    def word: Word = this match
      case Attested  => Word("attested")
      case Catalogue => Word("catalogue")

  enum Overlay(val wire: String, val label: String) derives CanEqual:
    case Boundaries extends Overlay("boundaries", "Boundaries")
    case Notes extends Overlay("notes", "My notes")

  enum States(val wire: String, val label: String) derives CanEqual:
    case Mid extends States("mid", "States at midpoint")
    case Start extends States("start", "States at start")
    case End extends States("end", "States at end")
    case Earliest extends States("earliest", "All states in period (earliest shape)")
    case Latest extends States("latest", "All states in period (latest shape)")

    def pick: PlacesOperations.Pick = this match
      case Mid      => PlacesOperations.Pick("mid")
      case Start    => PlacesOperations.Pick("start")
      case End      => PlacesOperations.Pick("end")
      case Earliest => PlacesOperations.Pick("earliest")
      case Latest   => PlacesOperations.Pick("latest")

  object States:
    def read(text: String): Option[States] = values.find(_.wire == text.trim)

  def statesHelp: String =
    "Which states the boundaries layer draws for the period. Sites use the same year, or the midpoint " +
      "for “all states in period”; playback shows one year at a time."

  def total: Int = Kind.values.length + Overlay.values.length

  type Word = Word.T
  object Word extends Newtype[String, Pure]:
    def read(text: String): Option[Word] = Option.when(text.trim.nonEmpty)(carry(text.trim))
    extension (word: Word) def text: String = unwrap(word)

  def defaults: PointLayers = PointLayers(hidden = Set(Kind.Sites, Kind.Events, Kind.Pictures), filters = Map.empty)

  def entries(layers: PointLayers): Vector[Hashed.Entry] =
    Kind.values.toVector.filter(kind => layers.visible(kind) != defaults.visible(kind)).map { kind =>
      Hashed.Entry(key = s"layer.${kind.wire}", text = if layers.visible(kind) then "shown" else "hidden")
    } ++ Field.values.toVector.flatMap(field =>
      layers.filters.get(field).map(word => Hashed.Entry(key = s"layer.${field.wire}", text = word.text))
    ) ++ Kind.values.toVector
      .filter(layers.undated.contains)
      .map(kind => Hashed.Entry(key = undatedKey(kind), text = "true")) ++
      Overlay.values.toVector
        .filter(layers.overlaid)
        .map(overlay => Hashed.Entry(key = s"layer.${overlay.wire}", text = "shown")) ++
      Option.when(layers.states != States.Mid)(Hashed.Entry(key = "states", text = layers.states.wire))

  def undatedKey(kind: Kind): String = s"${kind.wire}Undated"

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
    val undated = Kind.values
      .filter(kind => kind.undatable && entries.exists(entry => entry.key == undatedKey(kind) && entry.text == "true"))
      .toSet
    val overlays = Overlay.values
      .filter(overlay => entries.exists(entry => entry.key == s"layer.${overlay.wire}" && entry.text == "shown"))
      .toSet
    val states = entries.filter(_.key == "states").flatMap(entry => States.read(entry.text)).lastOption
    PointLayers(
      hidden = hidden,
      filters = filters,
      undated = undated,
      overlays = overlays,
      states = states.getOrElse(States.Mid)
    )

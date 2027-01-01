package com.histmersion
package web.explore

import java.util.Locale

final case class LayerChoice(
    word: Option[PointLayers.Word],
    label: String,
    icon: LayerChoice.Icon,
    group: Option[String] = None,
    hint: Option[String] = None
) derives CanEqual:
  def value: String = word.fold("")(_.text)

object LayerChoice:
  enum Icon derives CanEqual:
    case Layer(kind: PointLayers.Kind)
    case Tiers
    case Marker(shape: MapKey.Badge, glyph: Option[MarkerGlyph], tier: Option[PointLayers.Tier])
    case Plain

  def all(field: PointLayers.Field, offered: Vector[PointLayers.Word]): Vector[LayerChoice] =
    field match
      case PointLayers.Field.SiteType  => anyOf(field) +: sites(offered)
      case PointLayers.Field.EventKind => anyOf(field) +: events(offered)
      case PointLayers.Field.EventTier => anyOf(field) +: tiers
      case PointLayers.Field.Provider  =>
        anyOf(field) +: offered.distinct.map(word => plain(word, provider(word))).sortBy(_.label)
      case PointLayers.Field.License =>
        anyOf(field) +: offered.distinct.map(word => plain(word, licence(word))).sortBy(_.label)

  def chosen(choices: Vector[LayerChoice], word: Option[PointLayers.Word]): Option[LayerChoice] =
    choices.find(_.word == word).orElse(choices.headOption)

  private def plain(word: PointLayers.Word, label: String): LayerChoice = LayerChoice(Some(word), label, Icon.Plain)

  private def anyOf(field: PointLayers.Field): LayerChoice = field match
    case PointLayers.Field.EventTier =>
      LayerChoice(None, "all", Icon.Tiers, hint = Some("Every event, attested or not."))
    case PointLayers.Field.SiteType | PointLayers.Field.EventKind | PointLayers.Field.Provider |
        PointLayers.Field.License =>
      LayerChoice(None, "all", Icon.Layer(field.kind))

  private def sites(offered: Vector[PointLayers.Word]): Vector[LayerChoice] =
    SiteKind.values.toVector.map(kind =>
      LayerChoice(Some(kind.word), kind.label, Icon.Marker(MapKey.Badge.Circle, Some(kind.glyph), None))
    ) ++ offered.distinct
      .filter(word => SiteKind.read(word).isEmpty)
      .map(word =>
        LayerChoice(Some(word), word.text, Icon.Marker(MapKey.Badge.Circle, Some(MarkerGlyph.Unknown), None))
      )

  private def events(offered: Vector[PointLayers.Word]): Vector[LayerChoice] =
    EventKind.Group.values.toVector.flatMap { group =>
      val heading = Some(s"${group.wire} events")
      LayerChoice(
        PointLayers.Word.read(group.wire),
        s"all ${group.wire}",
        Icon.Layer(PointLayers.Kind.Events),
        group = heading
      ) +: EventKind.values.toVector
        .filter(kind => kind.group == group && kind != EventKind.Other)
        .flatMap(kind =>
          PointLayers.Word
            .read(kind.wire)
            .map(word =>
              LayerChoice(
                Some(word),
                kind.label,
                Icon.Marker(MapKey.Badge.Square, Some(kind.glyph), None),
                group = heading
              )
            )
        )
    } ++ offered.distinct
      .filter(word => EventKind.read(word.text).isEmpty && !EventKind.Group.values.exists(_.wire == word.text))
      .map(word => LayerChoice(Some(word), word.text, Icon.Marker(MapKey.Badge.Square, None, None)))

  private def tiers: Vector[LayerChoice] =
    PointLayers.Tier.values.toVector.map(tier =>
      LayerChoice(
        Some(tier.word),
        tier.label,
        Icon.Marker(MapKey.Badge.Square, None, Some(tier)),
        hint = Some(tier.hint)
      )
    )

  def provider(word: PointLayers.Word): String = word.text match
    case "source"                    => "source figures"
    case "wikimedia-commons"         => "Wikimedia Commons"
    case "calibre"                   => "Calibre library"
    case "open-library"              => "Open Library"
    case "met-museum"                => "The Metropolitan Museum of Art"
    case "cleveland-museum"          => "The Cleveland Museum of Art"
    case "art-institute-chicago"     => "The Art Institute of Chicago"
    case "library-of-congress"       => "Library of Congress"
    case "wikimedia-commons-depicts" => "Wikimedia Commons (depictions)"
    case "open-context"              => "Open Context"
    case "pleiades"                  => "Pleiades (linked Commons files)"
    case "smithsonian"               => "Smithsonian Institution"
    case "europeana"                 => "Europeana"
    case other                       => other

  def licence(word: PointLayers.Word): String =
    val text = word.text.trim
    if text.matches("(?i)CC0(?:[- ]1\\.0)?\\.?") then "CC0 1.0"
    else if text.matches("(?i)PDM(?:[- ]1\\.0)?") then "Public Domain Mark 1.0"
    else if text.matches("(?i)public[- ]domain|PD") then "Public domain"
    else creativeCommons(text).getOrElse(text)

  private def creativeCommons(text: String): Option[String] =
    text.split("[- ]").toVector.filter(_.nonEmpty).map(_.toUpperCase(Locale.ROOT)) match
      case "CC" +: "BY" +: rest =>
        val (terms, tail) = rest.span(Set("NC", "SA", "ND"))
        val (version, country) = tail.span(_.matches("\\d(\\.\\d)?"))
        Option.when(version.size <= 1 && country.size <= 1 && country.forall(_.matches("[A-Z]{2,3}")))(
          (Vector("CC", ("BY" +: terms).mkString("-")) ++ version ++ country).mkString(" ")
        )
      case _ => None

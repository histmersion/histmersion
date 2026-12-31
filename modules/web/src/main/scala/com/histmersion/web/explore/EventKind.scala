package com.histmersion
package web.explore

import java.util.Locale

enum EventKind(val wire: String, val label: String, val group: EventKind.Group, val glyph: MarkerGlyph)
    derives CanEqual:
  case Eruption extends EventKind("eruption", "eruption", EventKind.Group.Natural, MarkerGlyph.Mountain)
  case Earthquake extends EventKind("earthquake", "earthquake", EventKind.Group.Natural, MarkerGlyph.Activity)
  case Tsunami extends EventKind("tsunami", "tsunami", EventKind.Group.Natural, MarkerGlyph.Waves)
  case Flood extends EventKind("flood", "flood", EventKind.Group.Natural, MarkerGlyph.Droplets)
  case Drought extends EventKind("drought", "drought", EventKind.Group.Natural, MarkerGlyph.Sun)
  case Climate extends EventKind("climate_event", "climate event", EventKind.Group.Natural, MarkerGlyph.Thermometer)
  case Epidemic extends EventKind("epidemic", "epidemic", EventKind.Group.Natural, MarkerGlyph.Skull)
  case Famine extends EventKind("famine", "famine", EventKind.Group.Natural, MarkerGlyph.Wheat)
  case Disaster
      extends EventKind("natural_disaster", "natural disaster", EventKind.Group.Natural, MarkerGlyph.CloudLightning)
  case Battle extends EventKind("battle", "battle", EventKind.Group.Human, MarkerGlyph.Swords)
  case NavalBattle extends EventKind("naval_battle", "naval battle", EventKind.Group.Human, MarkerGlyph.Sailboat)
  case Siege extends EventKind("siege", "siege", EventKind.Group.Human, MarkerGlyph.Castle)
  case War extends EventKind("war", "war", EventKind.Group.Human, MarkerGlyph.Shield)
  case Revolt extends EventKind("revolt", "revolt", EventKind.Group.Human, MarkerGlyph.Megaphone)
  case Treaty extends EventKind("treaty", "treaty", EventKind.Group.Human, MarkerGlyph.Scroll)
  case Formation extends EventKind("polity_formation", "polity formation", EventKind.Group.Human, MarkerGlyph.Crown)
  case Collapse extends EventKind("collapse", "collapse", EventKind.Group.Human, MarkerGlyph.TrendingDown)
  case Destruction extends EventKind("destruction", "destruction", EventKind.Group.Human, MarkerGlyph.Flame)
  case Migration extends EventKind("migration", "migration", EventKind.Group.Human, MarkerGlyph.Footprints)
  case Invasion extends EventKind("invasion", "invasion", EventKind.Group.Human, MarkerGlyph.ArrowRight)
  case Technology
      extends EventKind("technological_change", "technological change", EventKind.Group.Human, MarkerGlyph.Lightbulb)
  case Culture extends EventKind("cultural_shift", "cultural shift", EventKind.Group.Human, MarkerGlyph.Sparkles)
  case Era extends EventKind("era", "era", EventKind.Group.Human, MarkerGlyph.Hourglass)
  case Construction extends EventKind("construction", "construction", EventKind.Group.Human, MarkerGlyph.Hammer)
  case Founding extends EventKind("founding", "founding", EventKind.Group.Human, MarkerGlyph.Flag)
  case Other extends EventKind("event", "event", EventKind.Group.Human, MarkerGlyph.CircleDot)

object EventKind:
  enum Group(val wire: String) derives CanEqual:
    case Natural extends Group("natural")
    case Human extends Group("human")

  private def aliases: Map[String, EventKind] = Map(
    "rebellion" -> Revolt,
    "uprising" -> Revolt,
    "sea_battle" -> NavalBattle,
    "volcanic_eruption" -> Eruption,
    "plague" -> Epidemic,
    "pandemic" -> Epidemic,
    "climate_change" -> Climate,
    "climatic_event" -> Climate,
    "reign" -> Era,
    "period" -> Era,
    "diplomatic_era" -> Era
  )

  def normal(written: String): String =
    written.trim
      .toLowerCase(Locale.ROOT)
      .map(character => if character == ' ' || character == '-' then '_' else character)

  def read(written: String): Option[EventKind] =
    val word = normal(written)
    values
      .find(_.wire == word)
      .orElse(aliases.get(word))
      .orElse(Option.when(word.endsWith("_era"))(Era))

  def of(written: Option[String]): EventKind = written.flatMap(read).getOrElse(Other)

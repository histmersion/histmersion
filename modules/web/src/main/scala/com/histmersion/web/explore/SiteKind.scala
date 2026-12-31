package com.histmersion
package web.explore

enum SiteKind(val wire: String, val label: String, val mark: String, val glyph: MarkerGlyph) derives CanEqual:
  case Settlement extends SiteKind("settlement", "settlement", "⌂", MarkerGlyph.Building)
  case Villa extends SiteKind("villa", "villa, house", "⌂", MarkerGlyph.House)
  case Fortification extends SiteKind("fortification", "fortification", "♜", MarkerGlyph.Castle)
  case Sanctuary extends SiteKind("sanctuary", "sanctuary, temple", "⛩", MarkerGlyph.Landmark)
  case Burial extends SiteKind("burial", "burial, tomb", "△", MarkerGlyph.Pyramid)
  case Mine extends SiteKind("mine", "mine, quarry", "⛏", MarkerGlyph.Pickaxe)
  case Port extends SiteKind("port", "port, harbour", "⚓", MarkerGlyph.Anchor)
  case Infrastructure extends SiteKind("infrastructure", "road, canal, cistern", "≡", MarkerGlyph.Route)
  case Bridge extends SiteKind("bridge", "bridge", "⌒", MarkerGlyph.Waves)
  case Aqueduct extends SiteKind("aqueduct", "aqueduct", "≈", MarkerGlyph.Droplets)
  case Tower extends SiteKind("tower", "tower", "♖", MarkerGlyph.Shield)
  case Theatre extends SiteKind("theatre", "theatre, amphitheatre", "◠", MarkerGlyph.Mask)
  case Findspot extends SiteKind("findspot", "find-spot, excavation", "✕", MarkerGlyph.Shovel)
  case Cave extends SiteKind("cave", "cave", "◗", MarkerGlyph.DoorOpen)
  case Palace extends SiteKind("palace", "palace", "♛", MarkerGlyph.Crown)
  case Monument extends SiteKind("monument", "monument, megalith", "▮", MarkerGlyph.Milestone)
  case Shipwreck extends SiteKind("shipwreck", "shipwreck", "⛵", MarkerGlyph.Ship)

  def word: PointLayers.Word = PointLayers.Word.read(wire).getOrElse(PointLayers.Word("settlement"))

object SiteKind:
  def read(word: PointLayers.Word): Option[SiteKind] = values.find(_.wire == word.text)

  def label(word: PointLayers.Word): String = read(word).fold(word.text)(kind => s"${kind.mark} ${kind.label}")

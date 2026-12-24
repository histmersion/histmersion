package com.histmersion
package web.explore

enum SiteKind(val wire: String, val label: String, val mark: String) derives CanEqual:
  case Settlement extends SiteKind("settlement", "settlement", "⌂")
  case Villa extends SiteKind("villa", "villa, house", "⌂")
  case Fortification extends SiteKind("fortification", "fortification", "♜")
  case Sanctuary extends SiteKind("sanctuary", "sanctuary, temple", "⛩")
  case Burial extends SiteKind("burial", "burial, tomb", "△")
  case Mine extends SiteKind("mine", "mine, quarry", "⛏")
  case Port extends SiteKind("port", "port, harbour", "⚓")
  case Infrastructure extends SiteKind("infrastructure", "road, canal, cistern", "≡")
  case Bridge extends SiteKind("bridge", "bridge", "⌒")
  case Aqueduct extends SiteKind("aqueduct", "aqueduct", "≈")
  case Tower extends SiteKind("tower", "tower", "♖")
  case Theatre extends SiteKind("theatre", "theatre, amphitheatre", "◠")
  case Findspot extends SiteKind("findspot", "find-spot, excavation", "✕")
  case Cave extends SiteKind("cave", "cave", "◗")
  case Palace extends SiteKind("palace", "palace", "♛")
  case Monument extends SiteKind("monument", "monument, megalith", "▮")
  case Shipwreck extends SiteKind("shipwreck", "shipwreck", "⛵")

  def word: PointLayers.Word = PointLayers.Word.read(wire).getOrElse(PointLayers.Word("settlement"))

object SiteKind:
  def read(word: PointLayers.Word): Option[SiteKind] = values.find(_.wire == word.text)

  def label(word: PointLayers.Word): String = read(word).fold(word.text)(kind => s"${kind.mark} ${kind.label}")

package com.histmersion
package web

import com.raquo.laminar.api.L.*
import com.histmersion.web.map.VectorStyle
import com.histmersion.api.VocabularyCodecs.given
import com.histmersion.api.basemap.BaseMapSource
import org.scalajs.dom
import org.scalajs.dom.window

import scala.scalajs.js
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

enum BaseMap(
    val wire: BaseMap.Wire,
    val label: BaseMap.Label,
    val vector: Option[VectorStyle],
    val url: Option[BaseMap.Url]
) derives CanEqual:
  case Readable extends BaseMap(BaseMap.Wire("readable"), BaseMap.Label("Readable"), Some(VectorStyle.Readable), None)
  case Physical extends BaseMap(BaseMap.Wire("physical"), BaseMap.Label("Physical"), Some(VectorStyle.Physical), None)
  case Standard extends BaseMap(BaseMap.Wire("standard"), BaseMap.Label("Standard (online)"), None, None)
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  case Muted
      extends BaseMap(
        BaseMap.Wire("muted"),
        BaseMap.Label("Muted (online)"),
        None,
        Some(BaseMap.Url(BaseMapSource.MutedTiles.value))
      )
  case Dark extends BaseMap(BaseMap.Wire("dark"), BaseMap.Label("Dark (online)"), None, None)

  def online: Boolean = vector.isEmpty

object BaseMap:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]
  type Label = Label.T
  object Label extends Newtype[String, Pure]:
    given Display[T] = Display(_.value)
  type Url = Url.T
  object Url extends Newtype[String, Pure]

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def fromWire(s: Wire): Option[BaseMap] =
    val w = s.value.trim.toLowerCase(java.util.Locale.ROOT)
    if w == "terrain" then Some(Readable) else values.find(_.wire.value == w)

  val online: List[BaseMap] = values.toList.filter(_.online)
  val vectors: List[BaseMap] = values.toList.filterNot(_.online)

  def tone(b: BaseMap, configured: MapTone): MapTone = b match
    case Standard => configured
    case Dark     => MapTone.Dark
    case _        => MapTone.Light

  def darkened(b: BaseMap, configured: MapTone): Boolean = b == Dark && configured == MapTone.Light

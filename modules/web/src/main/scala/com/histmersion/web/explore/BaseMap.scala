package com.histmersion
package web.explore

import java.util.Locale

enum BaseMap(val wire: String, val label: String) derives CanEqual:
  case Readable extends BaseMap("readable", "Readable")
  case Physical extends BaseMap("physical", "Physical")
  case Standard extends BaseMap("standard", "Standard (online)")
  case Dark extends BaseMap("dark", "Dark (online)")

  def vector: Option[BaseMap.VectorStyle] = this match
    case Readable        => Some(BaseMap.VectorStyle.Readable)
    case Physical        => Some(BaseMap.VectorStyle.Physical)
    case Standard | Dark => None

  def tone(configured: MapTone): MapTone = this match
    case Standard            => configured
    case Dark                => MapTone.Dark
    case Readable | Physical => MapTone.Light

  def darkened(configured: MapTone): Boolean = this == Dark && configured == MapTone.Light

object BaseMap:
  enum VectorStyle(val address: String) derives CanEqual:
    case Readable extends VectorStyle("/web/styles/readable.json")
    case Physical extends VectorStyle("/web/styles/physical.json")

  def read(wire: String): Option[BaseMap] =
    val asked = wire.trim.toLowerCase(Locale.ROOT)
    if asked == "terrain" then Some(Readable) else values.find(_.wire == asked)

  enum Downloaded derives CanEqual:
    case Present, Absent

  def chosen(asked: Option[BaseMap], downloaded: Downloaded): BaseMap =
    asked.filter(base => base.vector.isEmpty || downloaded == Downloaded.Present) match
      case Some(base) => base
      case None       => if downloaded == Downloaded.Present then Readable else Standard

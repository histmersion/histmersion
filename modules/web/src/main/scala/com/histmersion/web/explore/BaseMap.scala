package com.histmersion
package web.explore

import java.util.Locale

enum BaseMap(val wire: String, val label: String) derives CanEqual:
  case Readable extends BaseMap("readable", "Readable")
  case Physical extends BaseMap("physical", "Physical")
  case Standard extends BaseMap("standard", "Standard (online)")
  case Muted extends BaseMap("muted", "Muted (online)")
  case Dark extends BaseMap("dark", "Dark (online)")

  def vector: Option[BaseMap.VectorStyle] = this match
    case Readable                => Some(BaseMap.VectorStyle.Readable)
    case Physical                => Some(BaseMap.VectorStyle.Physical)
    case Standard | Muted | Dark => None

  def online: Option[BaseMap.OnlineTiles] = this match
    case Standard | Dark     => Some(BaseMap.OnlineTiles.Configured)
    case Muted               => Some(BaseMap.OnlineTiles.Muted)
    case Readable | Physical => None

  def tone(configured: MapTone): MapTone = this match
    case Standard                    => configured
    case Dark                        => MapTone.Dark
    case Readable | Physical | Muted => MapTone.Light

  def darkened(configured: MapTone): Boolean = this == Dark && configured == MapTone.Light

object BaseMap:
  enum VectorStyle(val address: String) derives CanEqual:
    case Readable extends VectorStyle("/web/styles/readable.json")
    case Physical extends VectorStyle("/web/styles/physical.json")

  def read(wire: String): Option[BaseMap] =
    val asked = wire.trim.toLowerCase(Locale.ROOT)
    if asked == "terrain" then Some(Readable) else values.find(_.wire == asked)

  enum OnlineTiles derives CanEqual:
    case Configured, Muted

  enum Downloaded derives CanEqual:
    case Present, Absent

  def chosen(asked: Option[BaseMap], downloaded: Downloaded): BaseMap =
    asked.filter(base => base.vector.isEmpty || downloaded == Downloaded.Present) match
      case Some(base) => base
      case None       => if downloaded == Downloaded.Present then Readable else Standard

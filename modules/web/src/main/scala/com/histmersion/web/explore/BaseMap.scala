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

  enum Source derives CanEqual:
    case Local, Online

  object Source:
    def of(word: String): Source = if word.trim.equalsIgnoreCase("local") then Local else Online

  final case class Offline(downloaded: Downloaded, source: Source, lacking: Map[BaseMap, Vector[String]])
      derives CanEqual:
    def offered: Vector[BaseMap] = source match
      case Source.Local  => values.toVector.filter(_.vector.isDefined)
      case Source.Online => values.toVector

    def fallback: BaseMap =
      if downloaded == Downloaded.Present && lacking.get(Readable).forall(_.isEmpty) then Readable else Physical

    def label(base: BaseMap): String =
      if base.vector.isEmpty then base.label
      else if downloaded == Downloaded.Absent then s"${base.label} — not downloaded"
      else if lacking.get(base).exists(_.nonEmpty) then s"${base.label} — needs the full download"
      else base.label

  object Offline:
    def of(downloaded: Downloaded): Offline = Offline(downloaded, Source.Online, Map.empty)

  def chosen(asked: Option[BaseMap], offline: Offline): BaseMap =
    offline.source match
      case Source.Local  => asked.filter(_.vector.isDefined).getOrElse(offline.fallback)
      case Source.Online =>
        asked.filter(base => base.vector.isEmpty || offline.downloaded == Downloaded.Present) match
          case Some(base) => base
          case None       => if offline.downloaded == Downloaded.Present then Readable else Standard

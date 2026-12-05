package com.histmersion.util.plugins

import com.histmersion.kernel.Newtype
import com.histmersion.plugin.api.Plugin
import io.github.iltotore.iron.constraint.string.Match

final case class Lineup(admitted: Vector[Plugin.Info], problems: Vector[PluginSet.Problem])

object Lineup:
  type Name = Name.T
  object Name extends Newtype[String, Match["[a-z0-9][a-z0-9-]*"]]

  def of(found: Vector[Plugin.Info], order: Vector[Plugin.Info.Id], host: Plugin.Spi): Lineup =
    val ids = found.map(_.id)
    val duplicated = ids.diff(ids.distinct).toSet
    val judged = found.map(info => info -> refusal(info, duplicated, host))
    val admitted = judged.collect { case (info, None) => info }
    val listed = order.distinct.flatMap(id => admitted.find(_.id == id))
    val rest = admitted.filterNot(info => listed.exists(_.id == info.id)).sortBy(_.id)
    val missing = order.distinct.filterNot(ids.contains).map(PluginSet.Problem.NotInstalled(_))
    Lineup(listed ++ rest, judged.flatMap(_._2).distinct ++ missing)

  private def refusal(info: Plugin.Info, duplicated: Set[Plugin.Info.Id], host: Plugin.Spi): Option[PluginSet.Problem] =
    if duplicated.contains(info.id) then Some(PluginSet.Problem.Duplicate(info.id))
    else if info.spi != host then Some(PluginSet.Problem.OtherSpi(info.id, built = info.spi, host = host))
    else if Name.lift.parsed(info.id).isLeft then Some(PluginSet.Problem.Misnamed(info.id))
    else if reserved.contains(info.id) then Some(PluginSet.Problem.Reserved(info.id))
    else None

  private def reserved: Set[Plugin.Info.Id] = Set(Plugin.Info.Id("order"))

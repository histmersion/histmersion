package com.histmersion
package domain.catalogue.events

import com.histmersion.pluginhost.{PluginEvents, SpiValues}
import com.histmersion.util.problem.Problem

import com.histmersion.api.catalogue.CatalogProviderInfo
import com.histmersion.plugin.*

import scala.collection.immutable.ListMap
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
object BuiltinCatalogues:

  final case class Entry(plugin: util.plugins.Plugin.Id, name: CatalogProviderInfo.Id):
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def title: String = CatalogProvider.info(name).fold(name.value)(_.title.value)

  val entries: List[Entry] = List(
    Entry(util.plugins.Plugin.Id("events-gvp"), CatalogProvider.Gvp),
    Entry(util.plugins.Plugin.Id("events-noaa"), CatalogProvider.Noaa),
    Entry(util.plugins.Plugin.Id("events-wikidata"), CatalogProvider.Wikidata)
  )

  val pluginIds: Set[util.plugins.Plugin.Id] = entries.map(_.plugin).toSet

  val aliases: Map[CatalogProviderInfo.Id, CatalogProviderInfo.Id] = Map(
    CatalogProviderInfo.Id("smithsonian") -> CatalogProvider.Gvp,
    CatalogProviderInfo.Id("volcano") -> CatalogProvider.Gvp,
    CatalogProviderInfo.Id("ncei") -> CatalogProvider.Noaa,
    CatalogProviderInfo.Id("wd") -> CatalogProvider.Wikidata
  )

  val reserved: Set[CatalogProviderInfo.Id] = CatalogProvider.all.toSet ++ aliases.keySet

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def canonical(asked: CatalogProviderInfo.Id): CatalogProviderInfo.Id =
    val s = CatalogProviderInfo.Id(asked.value.trim.toLowerCase(java.util.Locale.ROOT))
    aliases.getOrElse(s, s)

  def ordered(registered: List[CatalogProviderInfo.Id]): List[CatalogProviderInfo.Id] =
    CatalogProvider.all.filter(registered.contains) ++ registered.filterNot(CatalogProvider.all.contains)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def resolve(
      asked: CatalogProviderInfo.Id,
      catalogues: ListMap[CatalogProviderInfo.Id, EventCatalogue]
  ): Either[Problem, CatalogProviderInfo.Id] =
    val name = canonical(asked)
    if catalogues.contains(name) then Right(name)
    else
      entries.find(_.name == name) match
        case Some(e) =>
          Left(
            Problem.Refused.Disabled(
              Problem.Refused.Feature(s"${e.title} ($name)"),
              Problem.SettingKey(s"histmersion.plugins.${e.plugin}.enabled"),
              None,
              None
            )
          )
        case None =>
          Left(
            Problem.Invalid.Broken.here(
              Problem.Invalid.Rule
                .EventCatalogue(
                  Problem.Raw(asked.value.trim),
                  ordered(catalogues.keys.toList).toVector.map(Problem.Raw.of(_))
                )
            )
          )

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def info(
      name: CatalogProviderInfo.Id,
      catalogues: ListMap[CatalogProviderInfo.Id, EventCatalogue]
  ): Option[CatalogProviderInfo] =
    catalogues.get(name) match
      case None    => CatalogProvider.info(name)
      case Some(c) =>
        PluginEvents.safe(
          CatalogProviderInfo(
            name,
            CatalogProviderInfo.Title(c.title.value),
            CatalogProviderInfo.Licence(SpiValues.licenceOf(c.licence).value),
            CatalogProviderInfo.Citation(c.citation.value),
            CatalogProviderInfo.Home(c.home.value)
          )
        )

  def infos(catalogues: ListMap[CatalogProviderInfo.Id, EventCatalogue]): List[CatalogProviderInfo] =
    ordered(catalogues.keys.toList).flatMap(info(_, catalogues))

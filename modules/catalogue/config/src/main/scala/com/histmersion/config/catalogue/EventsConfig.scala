package com.histmersion
package config.catalogue

import kernel.Newtype
import kernel.boundary.config.NewtypeConfig.given
import util.http.Url

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.github.iltotore.iron.constraint.any.Pure
import org.ekrich.config.Config

final case class EventsConfig(
    timeoutSeconds: EventsConfig.TimeoutSeconds,
    minYear: EventsConfig.MinYear,
    maxYear: EventsConfig.MaxYear,
    region: EventsConfig.Region,
    mergeKm: EventsConfig.MergeKm,
    mergeYears: EventsConfig.MergeYears,
    defaultLimit: EventsConfig.DefaultLimit,
    correctionsLimit: EventsConfig.CorrectionsLimit,
    fullSetMax: EventsConfig.FullSetMax,
    citingArticles: EventsConfig.CitingArticles,
    rederiveBatch: EventsConfig.RederiveBatch,
    gvp: EventsConfig.Gvp,
    noaa: EventsConfig.Noaa,
    wikidata: EventsConfig.Wikidata,
    links: EventsConfig.Links,
    leads: EventsConfig.Leads,
    siteTypes: EventsConfig.SiteTypes,
    catalogues: Vector[EventsConfig.Catalogue]
) derives ConfigReader

object EventsConfig:
  final case class Gvp(
      url: Url,
      windowYears: Gvp.WindowYears,
      pageSize: Gvp.PageSize,
      requestIntervalMs: Gvp.RequestIntervalMs,
      regionMinVei: Gvp.RegionMinVei,
      outsideMinVei: Gvp.OutsideMinVei,
      floorYear: Gvp.FloorYear
  ) derives ConfigReader

  object Gvp:
    type WindowYears = WindowYears.T
    object WindowYears extends Newtype[Int, Pure]
    type PageSize = PageSize.T
    object PageSize extends Newtype[Int, Pure]
    type RequestIntervalMs = RequestIntervalMs.T
    object RequestIntervalMs extends Newtype[Int, Pure]
    type RegionMinVei = RegionMinVei.T
    object RegionMinVei extends Newtype[Int, Pure]
    type OutsideMinVei = OutsideMinVei.T
    object OutsideMinVei extends Newtype[Int, Pure]
    type FloorYear = FloorYear.T
    object FloorYear extends Newtype[Long, Pure]

  final case class Noaa(
      url: Url,
      pageSize: Noaa.PageSize,
      requestIntervalMs: Noaa.RequestIntervalMs,
      datasets: Noaa.Datasets,
      regionMinMagnitude: Noaa.RegionMinMagnitude,
      outsideMinMagnitude: Noaa.OutsideMinMagnitude
  ) derives ConfigReader

  object Noaa:
    type PageSize = PageSize.T
    object PageSize extends Newtype[Int, Pure]
    type RequestIntervalMs = RequestIntervalMs.T
    object RequestIntervalMs extends Newtype[Int, Pure]
    type Datasets = Datasets.T
    object Datasets extends Newtype[String, Pure]
    type RegionMinMagnitude = RegionMinMagnitude.T
    object RegionMinMagnitude extends Newtype[Double, Pure]
    type OutsideMinMagnitude = OutsideMinMagnitude.T
    object OutsideMinMagnitude extends Newtype[Double, Pure]

  final case class Wikidata(
      sparqlUrl: Url,
      apiUrl: Url,
      requestIntervalMs: Wikidata.RequestIntervalMs,
      apiIntervalMs: Wikidata.ApiIntervalMs,
      classes: Wikidata.Classes,
      languages: Wikidata.Languages,
      batch: Wikidata.Batch
  ) derives ConfigReader

  object Wikidata:
    type RequestIntervalMs = RequestIntervalMs.T
    object RequestIntervalMs extends Newtype[Int, Pure]
    type ApiIntervalMs = ApiIntervalMs.T
    object ApiIntervalMs extends Newtype[Int, Pure]
    type Classes = Classes.T
    object Classes extends Newtype[String, Pure]
    type Languages = Languages.T
    object Languages extends Newtype[String, Pure]
    type Batch = Batch.T
    object Batch extends Newtype[Int, Pure]

  final case class Links(
      km: Links.Km,
      years: Links.Years,
      nameWeight: Links.NameWeight,
      findingWeight: Links.FindingWeight,
      minScore: Links.MinScore,
      minNameChars: Links.MinNameChars,
      maxCandidates: Links.MaxCandidates,
      sourcesPerName: Links.SourcesPerName,
      nearFindings: Links.NearFindings,
      batch: Links.Batch
  ) derives ConfigReader

  object Links:
    type Km = Km.T
    object Km extends Newtype[Double, Pure]
    type Years = Years.T
    object Years extends Newtype[Long, Pure]
    type NameWeight = NameWeight.T
    object NameWeight extends Newtype[Double, Pure]
    type FindingWeight = FindingWeight.T
    object FindingWeight extends Newtype[Double, Pure]
    type MinScore = MinScore.T
    object MinScore extends Newtype[Double, Pure]
    type MinNameChars = MinNameChars.T
    object MinNameChars extends Newtype[Int, Pure]
    type MaxCandidates = MaxCandidates.T
    object MaxCandidates extends Newtype[Int, Pure]
    type SourcesPerName = SourcesPerName.T
    object SourcesPerName extends Newtype[Int, Pure]
    type NearFindings = NearFindings.T
    object NearFindings extends Newtype[Int, Pure]
    type Batch = Batch.T
    object Batch extends Newtype[Int, Pure]

  final case class Leads(
      km: Leads.Km,
      years: Leads.Years,
      articleKm: Leads.ArticleKm,
      largeVei: Leads.LargeVei,
      largeMagnitude: Leads.LargeMagnitude,
      articleLimit: Leads.ArticleLimit
  ) derives ConfigReader

  object Leads:
    type Km = Km.T
    object Km extends Newtype[Double, Pure]
    type Years = Years.T
    object Years extends Newtype[Long, Pure]
    type ArticleKm = ArticleKm.T
    object ArticleKm extends Newtype[Double, Pure]
    type LargeVei = LargeVei.T
    object LargeVei extends Newtype[Int, Pure]
    type LargeMagnitude = LargeMagnitude.T
    object LargeMagnitude extends Newtype[Double, Pure]
    type ArticleLimit = ArticleLimit.T
    object ArticleLimit extends Newtype[Int, Pure]

  final case class SiteTypes(
      batch: SiteTypes.Batch,
      superclassDepth: SiteTypes.SuperclassDepth
  ) derives ConfigReader

  object SiteTypes:
    type Batch = Batch.T
    object Batch extends Newtype[Int, Pure]
    type SuperclassDepth = SuperclassDepth.T
    object SuperclassDepth extends Newtype[Int, Pure]

  final case class Catalogue(
      id: Catalogue.Id,
      title: Catalogue.Title,
      licence: Catalogue.Licence,
      citation: Catalogue.Citation,
      home: Url
  ) derives ConfigReader

  object Catalogue:
    type Id = Id.T
    object Id extends Newtype[String, Pure]
    type Title = Title.T
    object Title extends Newtype[String, Pure]
    type Licence = Licence.T
    object Licence extends Newtype[String, Pure]
    type Citation = Citation.T
    object Citation extends Newtype[String, Pure]

  final case class Block(events: EventsConfig) derives ConfigReader

  final case class Root(histmersion: Block) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, EventsConfig] =
    ConfigReader[Root].from(root.root).map(_.histmersion.events)

  type TimeoutSeconds = TimeoutSeconds.T
  object TimeoutSeconds extends Newtype[Int, Pure]
  type MinYear = MinYear.T
  object MinYear extends Newtype[Long, Pure]
  type MaxYear = MaxYear.T
  object MaxYear extends Newtype[Long, Pure]
  type Region = Region.T
  object Region extends Newtype[String, Pure]
  type MergeKm = MergeKm.T
  object MergeKm extends Newtype[Double, Pure]
  type MergeYears = MergeYears.T
  object MergeYears extends Newtype[Long, Pure]
  type DefaultLimit = DefaultLimit.T
  object DefaultLimit extends Newtype[Int, Pure]
  type CorrectionsLimit = CorrectionsLimit.T
  object CorrectionsLimit extends Newtype[Int, Pure]
  type FullSetMax = FullSetMax.T
  object FullSetMax extends Newtype[Int, Pure]
  type CitingArticles = CitingArticles.T
  object CitingArticles extends Newtype[Int, Pure]
  type RederiveBatch = RederiveBatch.T
  object RederiveBatch extends Newtype[Int, Pure]

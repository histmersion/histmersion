package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.CataloguePlaces)
final case class PlacesConfig(
    pointToleranceKm: PlacesConfig.PointToleranceKm,
    searchLimit: PlacesConfig.SearchLimit,
    childrenLimit: PlacesConfig.ChildrenLimit,
    treeLimit: PlacesConfig.TreeLimit,
    treeDepth: PlacesConfig.TreeDepth,
    seedDir: PlacesConfig.SeedDir,
    importBatch: PlacesConfig.ImportBatch,
    geocodePlaceholderMin: PlacesConfig.GeocodePlaceholderMin,
    geocodeRepairKm: PlacesConfig.GeocodeRepairKm,
    modernFrom: PlacesConfig.ModernFrom,
    sources: PlaceSourcesConfig,
    placeholderAreaShare: PlacesConfig.PlaceholderAreaShare,
    geoMaxLimit: PlacesConfig.GeoLimit,
    fetchTimeoutSeconds: PlacesConfig.FetchTimeoutSeconds,
    fetchConnectTimeoutSeconds: PlacesConfig.FetchConnectTimeoutSeconds
) derives ConfigReader:
  def geoLimit(requested: Option[PlacesConfig.GeoLimit], dflt: PlacesConfig.GeoLimit): PlacesConfig.GeoLimit =
    val cap = geoMaxLimit.atLeastOne
    requested.filter(_.isPositive).getOrElse(dflt).atLeastOne.atMost(cap)

object PlacesConfig:
  type GeoLimit = GeoLimit.T
  object GeoLimit extends Newtype[Int, Pure]:
    extension (l: T)
      def isPositive: Boolean = l.value > 0
      def atLeastOne: T = GeoLimit(l.value.max(1))
      def atMost(cap: T): T = GeoLimit(l.value.min(cap.value))

  type PointToleranceKm = PointToleranceKm.T
  object PointToleranceKm extends Newtype[Double, Pure]
  type SearchLimit = SearchLimit.T
  object SearchLimit extends Newtype[Int, Pure]
  type ChildrenLimit = ChildrenLimit.T
  object ChildrenLimit extends Newtype[Int, Pure]
  type TreeLimit = TreeLimit.T
  object TreeLimit extends Newtype[Int, Pure]
  type TreeDepth = TreeDepth.T
  object TreeDepth extends Newtype[Int, Pure]
  type SeedDir = SeedDir.T
  object SeedDir extends Newtype[String, Pure]
  type ImportBatch = ImportBatch.T
  object ImportBatch extends Newtype[Int, Pure]
  type GeocodePlaceholderMin = GeocodePlaceholderMin.T
  object GeocodePlaceholderMin extends Newtype[Int, Pure]
  type GeocodeRepairKm = GeocodeRepairKm.T
  object GeocodeRepairKm extends Newtype[Double, Pure]
  type ModernFrom = ModernFrom.T
  object ModernFrom extends Newtype[Long, Pure]
  type PlaceholderAreaShare = PlaceholderAreaShare.T
  object PlaceholderAreaShare extends Newtype[Double, Pure]
  type FetchTimeoutSeconds = FetchTimeoutSeconds.T
  object FetchTimeoutSeconds extends Newtype[Int, Pure]
  type FetchConnectTimeoutSeconds = FetchConnectTimeoutSeconds.T
  object FetchConnectTimeoutSeconds extends Newtype[Int, Pure]

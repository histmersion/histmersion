package com.histmersion
package config.catalogue

import domain.catalogue.gazetteer.{Gazetteer, GazetteerService}
import domain.kernel.time.Year
import kernel.Newtype
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.Transformer
import org.ekrich.config.Config

final case class PlacesConfig(
    pointToleranceKm: PlacesConfig.PointToleranceKm,
    searchLimit: PlacesConfig.SearchLimit,
    searchCandidates: PlacesConfig.SearchCandidates,
    shapeCacheBytes: PlacesConfig.ShapeCacheBytes,
    childrenLimit: PlacesConfig.ChildrenLimit,
    treeLimit: PlacesConfig.TreeLimit,
    treeDepth: PlacesConfig.TreeDepth,
    seedDir: PlacesConfig.SeedDir,
    importBatch: PlacesConfig.ImportBatch,
    geocodePlaceholderMin: PlacesConfig.GeocodePlaceholderMin,
    geocodeRepairKm: PlacesConfig.GeocodeRepairKm,
    placeholderAreaShare: PlacesConfig.PlaceholderAreaShare,
    modernFrom: Year,
    geoMaxLimit: PlacesConfig.GeoMaxLimit,
    fetchTimeoutSeconds: PlacesConfig.FetchTimeoutSeconds,
    fetchConnectTimeoutSeconds: PlacesConfig.FetchConnectTimeoutSeconds,
    sources: PlacesConfig.Sources
) derives ConfigReader

object PlacesConfig:
  final case class Sources(
      dir: PlacesConfig.Dir,
      lpfDir: PlacesConfig.LpfDir,
      manifest: PlacesConfig.Manifest,
      batch: PlacesConfig.Batch,
      maxLpfMb: PlacesConfig.MaxLpfMb,
      downloadTimeoutSeconds: PlacesConfig.DownloadTimeoutSeconds,
      openStartWindowYears: PlacesConfig.OpenStartWindowYears,
      pointAreaKinds: PlacesConfig.PointAreaKinds,
      pointAreaFixBatch: PlacesConfig.PointAreaFixBatch,
      pointAreaFixSeconds: PlacesConfig.PointAreaFixSeconds
  ) derives ConfigReader

  final case class Block(places: PlacesConfig) derives ConfigReader

  final case class Root(histmersion: Block) derives ConfigReader

  def pleiadesExtant: Year = Year(2100L)

  def settings(root: Config): Either[ConfigDecodingError, PlacesConfig] =
    ConfigReader[Root].from(root.root).map(_.histmersion.places)

  type PointToleranceKm = PointToleranceKm.T
  object PointToleranceKm extends Newtype[Double, Pure]:
    given Transformer[PointToleranceKm, GazetteerService.ToleranceKm]:
      def transform(value: PointToleranceKm): GazetteerService.ToleranceKm =
        GazetteerService.ToleranceKm.lift.rewrapped(value)

  type SearchLimit = SearchLimit.T
  object SearchLimit extends Newtype[Int, Pure]

  type SearchCandidates = SearchCandidates.T
  object SearchCandidates extends Newtype[Int, Pure]

  type ShapeCacheBytes = ShapeCacheBytes.T
  object ShapeCacheBytes extends Newtype[Long, Pure]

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

  type PlaceholderAreaShare = PlaceholderAreaShare.T
  object PlaceholderAreaShare extends Newtype[Double, Pure]

  type GeoMaxLimit = GeoMaxLimit.T
  object GeoMaxLimit extends Newtype[Int, Pure]

  type FetchTimeoutSeconds = FetchTimeoutSeconds.T
  object FetchTimeoutSeconds extends Newtype[Int, Pure]

  type FetchConnectTimeoutSeconds = FetchConnectTimeoutSeconds.T
  object FetchConnectTimeoutSeconds extends Newtype[Int, Pure]

  type Dir = Dir.T
  object Dir extends Newtype[String, Pure]

  type LpfDir = LpfDir.T
  object LpfDir extends Newtype[String, Pure]

  type Manifest = Manifest.T
  object Manifest extends Newtype[String, Pure]

  type Batch = Batch.T
  object Batch extends Newtype[Int, Pure]

  type MaxLpfMb = MaxLpfMb.T
  object MaxLpfMb extends Newtype[Int, Pure]

  type DownloadTimeoutSeconds = DownloadTimeoutSeconds.T
  object DownloadTimeoutSeconds extends Newtype[Int, Pure]

  type OpenStartWindowYears = OpenStartWindowYears.T
  object OpenStartWindowYears extends Newtype[Int, Pure]

  type PointAreaKinds = PointAreaKinds.T
  object PointAreaKinds extends Newtype[String, Pure]:
    given Transformer[PointAreaKinds, Gazetteer.PointAreaKinds]:
      def transform(value: PointAreaKinds): Gazetteer.PointAreaKinds =
        Gazetteer.PointAreaKinds.lift.rewrapped(value)

  type PointAreaFixBatch = PointAreaFixBatch.T
  object PointAreaFixBatch extends Newtype[Int, Pure]

  type PointAreaFixSeconds = PointAreaFixSeconds.T
  object PointAreaFixSeconds extends Newtype[Int, Pure]

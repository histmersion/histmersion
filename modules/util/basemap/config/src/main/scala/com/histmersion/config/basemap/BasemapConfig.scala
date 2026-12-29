package com.histmersion
package config.basemap

import kernel.Newtype
import kernel.boundary.config.NewtypeConfig.given
import util.http.{Client, Url}

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader, CoproductHint}
import io.github.iltotore.iron.constraint.any.Pure
import org.ekrich.config.{Config, ConfigValue, ConfigValueFactory}

import java.util.Locale

final case class BasemapConfig(
    dir: BasemapConfig.Dir,
    bbox: BasemapConfig.Bbox,
    tileCacheSeconds: BasemapConfig.TileCacheSeconds,
    mapMaxZoom: BasemapConfig.MapMaxZoom,
    fetchHosts: Vector[BasemapConfig.FetchHost],
    maxRequestMb: BasemapConfig.MaxRequestMb,
    minFreeGb: BasemapConfig.MinFreeGb,
    requestGapMs: BasemapConfig.RequestGapMs,
    overfetch: BasemapConfig.Overfetch,
    timeoutSeconds: Client.Seconds,
    retries: BasemapConfig.Retries,
    sampling: BasemapConfig.Sampling,
    vector: BasemapConfig.VectorLayer,
    terrain: BasemapConfig.Layer,
    labels: BasemapConfig.LabelLayer,
    bathymetry: BasemapConfig.BathymetryLayer
) derives ConfigReader

object BasemapConfig:
  final case class BathymetryLayer(
      source: BathymetryLayer.Source,
      url: Url,
      maxZoom: Layer.MaxZoom,
      attribution: Layer.Attribution,
      requestGapMs: BathymetryLayer.RequestGapMs,
      maxTiles: BathymetryLayer.MaxTiles,
      estimatedTileBytes: BathymetryLayer.EstimatedTileBytes,
      gebco: GebcoLayer,
      onDemand: Option[OnDemand] = None
  ) derives ConfigReader

  object BathymetryLayer:
    enum Source derives CanEqual, ConfigReader:
      case Etopo1, Gebco
    object Source:
      given CoproductHint.Wrapped[Source] =
        CoproductHint.Wrapped(transformConstructorNames = _.toLowerCase(Locale.ROOT))
    type RequestGapMs = RequestGapMs.T
    object RequestGapMs extends Newtype[Long, Pure]
    type MaxTiles = MaxTiles.T
    object MaxTiles extends Newtype[Int, Pure]
    type EstimatedTileBytes = EstimatedTileBytes.T
    object EstimatedTileBytes extends Newtype[Long, Pure]

  final case class GebcoLayer(
      url: Url,
      tileDegrees: GebcoLayer.TileDegrees,
      maxZoom: Layer.MaxZoom,
      attribution: Layer.Attribution,
      headerBytes: GebcoLayer.HeaderBytes,
      maxRows: GebcoLayer.MaxRows,
      maxGrids: GebcoLayer.MaxGrids,
      rowCacheMb: GebcoLayer.RowCacheMb
  ) derives ConfigReader

  object GebcoLayer:
    type TileDegrees = TileDegrees.T
    object TileDegrees extends Newtype[Int, Pure]
    type HeaderBytes = HeaderBytes.T
    object HeaderBytes extends Newtype[Long, Pure]
    type MaxRows = MaxRows.T
    object MaxRows extends Newtype[Int, Pure]
    type MaxGrids = MaxGrids.T
    object MaxGrids extends Newtype[Int, Pure]
    type RowCacheMb = RowCacheMb.T
    object RowCacheMb extends Newtype[Long, Pure]:
      extension (size: RowCacheMb) def bytes: ByteLimit = ByteLimit.of(unwrap(size) * 1024L * 1024L)

  final case class LabelLayer(
      url: Url,
      maxZoom: Layer.MaxZoom,
      attribution: Layer.Attribution,
      files: Vector[LabelLayer.File],
      maxFeatures: LabelLayer.MaxFeatures,
      maxTiles: LabelLayer.MaxTiles,
      maxGeneratedMb: LabelLayer.MaxGeneratedMb,
      estimatedBytes: LabelLayer.EstimatedBytes,
      language: LabelLayer.Language
  ) derives ConfigReader

  object LabelLayer:
    type File = File.T
    object File extends Newtype[String, Pure]
    type MaxFeatures = MaxFeatures.T
    object MaxFeatures extends Newtype[Int, Pure]
    type MaxTiles = MaxTiles.T
    object MaxTiles extends Newtype[Int, Pure]
    type MaxGeneratedMb = MaxGeneratedMb.T
    object MaxGeneratedMb extends Newtype[Long, Pure]:
      extension (size: MaxGeneratedMb) def bytes: ByteLimit = ByteLimit.of(unwrap(size) * 1024L * 1024L)
    type EstimatedBytes = EstimatedBytes.T
    object EstimatedBytes extends Newtype[Long, Pure]
    type Language = Language.T
    object Language extends Newtype[String, Pure]

  final case class Sampling(
      maxPixels: Sampling.MaxPixels,
      decodedCacheEntries: Sampling.DecodedCacheEntries,
      renderedCacheEntries: Sampling.RenderedCacheEntries,
      ancestorLevels: Sampling.AncestorLevels
  ) derives ConfigReader

  object Sampling:
    type MaxPixels = MaxPixels.T
    object MaxPixels extends Newtype[Int, Pure]
    type DecodedCacheEntries = DecodedCacheEntries.T
    object DecodedCacheEntries extends Newtype[Int, Pure]
    type RenderedCacheEntries = RenderedCacheEntries.T
    object RenderedCacheEntries extends Newtype[Int, Pure]
    type AncestorLevels = AncestorLevels.T
    object AncestorLevels extends Newtype[Int, Pure]

  final case class VectorLayer(
      url: Url,
      maxZoom: Layer.MaxZoom,
      attribution: Layer.Attribution,
      buildsUrl: Url,
      build: Layer.Build,
      drop: VectorDrop = VectorDrop(""),
      onDemand: Option[OnDemand] = None
  ) derives ConfigReader

  final case class Layer(
      url: Url,
      maxZoom: Layer.MaxZoom,
      attribution: Layer.Attribution,
      focusRegions: Vector[FocusRegion] = Vector.empty,
      onDemand: Option[OnDemand] = None
  ) derives ConfigReader

  final case class OnDemand(
      enabled: OnDemand.Enabled,
      maxZoom: Layer.MaxZoom,
      cacheGb: OnDemand.Gigabytes,
      concurrency: OnDemand.Concurrency,
      requestsPerSecond: OnDemand.Rate,
      retryAfterSeconds: OnDemand.Seconds
  ) derives ConfigReader
  object OnDemand:
    type Enabled = Enabled.T
    object Enabled extends Newtype[Boolean, Pure]:
      extension (value: Enabled) def enabled: Boolean = unwrap(value)
    type Gigabytes = Gigabytes.T
    object Gigabytes extends Newtype[Double, Pure]:
      extension (value: Gigabytes) def bytes: ByteLimit = ByteLimit.of((unwrap(value) * 1e9).toLong)
    type Concurrency = Concurrency.T
    object Concurrency extends Newtype[Int, Pure]
    type Rate = Rate.T
    object Rate extends Newtype[Double, Pure]
    type Seconds = Seconds.T
    object Seconds extends Newtype[Long, Pure]

  type VectorDrop = VectorDrop.T
  object VectorDrop extends Newtype[String, Pure]

  type FocusRegion = FocusRegion.T
  object FocusRegion extends Newtype[String, Pure]

  object Layer:
    type Build = Build.T
    object Build extends Newtype[String, Pure]

    type MaxZoom = MaxZoom.T
    object MaxZoom extends Newtype[Int, Pure]

    type Attribution = Attribution.T
    object Attribution extends Newtype[String, Pure]

  final case class Block(basemap: BasemapConfig) derives ConfigReader

  final case class Root(histmersion: Block) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, BasemapConfig] =
    ConfigReader[Root].from(root.root).map(_.histmersion.basemap)

  type Dir = Dir.T
  object Dir extends Newtype[String, Pure]

  type Bbox = Bbox.T
  object Bbox extends Newtype[String, Pure]

  type TileCacheSeconds = TileCacheSeconds.T
  object TileCacheSeconds extends Newtype[Int, Pure]

  type MapMaxZoom = MapMaxZoom.T
  object MapMaxZoom extends Newtype[Int, Pure]

  type MaxRequestMb = MaxRequestMb.T
  object MaxRequestMb extends Newtype[Long, Pure]:
    extension (size: MaxRequestMb) def bytes: ByteLimit = ByteLimit.of(unwrap(size) * 1024L * 1024L)

  type MinFreeGb = MinFreeGb.T
  object MinFreeGb extends Newtype[Double, Pure]:
    extension (size: MinFreeGb) def bytes: ByteLimit = ByteLimit.of((unwrap(size) * 1e9).toLong)

  type RequestGapMs = RequestGapMs.T
  object RequestGapMs extends Newtype[Long, Pure]

  type Retries = Retries.T
  object Retries extends Newtype[Int, Pure]

  type Overfetch = Overfetch.T
  object Overfetch extends Newtype[Double, Pure]

  type ByteLimit = ByteLimit.T
  object ByteLimit extends Newtype[Long, Pure]:
    private[basemap] def of(raw: Long): ByteLimit = carry(raw)

  type FetchHost = FetchHost.T
  object FetchHost extends Newtype[String, Pure]

  private given hosts: ConfigReader[Vector[FetchHost]] = (value: ConfigValue) =>
    ConfigReader[String].from(value).flatMap { raw =>
      raw
        .split(",")
        .toVector
        .map(_.trim)
        .filter(_.nonEmpty)
        .foldLeft[Either[ConfigDecodingError, Vector[FetchHost]]](Right(Vector.empty)) { (held, host) =>
          held.flatMap(found =>
            ConfigReader[FetchHost].from(ConfigValueFactory.fromAnyRef(host)).map(one => found :+ one)
          )
        }
    }

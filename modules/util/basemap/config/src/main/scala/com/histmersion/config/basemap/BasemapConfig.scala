package com.histmersion.config.basemap

import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import com.histmersion.util.http.Url
import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.github.iltotore.iron.constraint.any.Pure
import org.ekrich.config.{Config, ConfigValue, ConfigValueFactory}

final case class BasemapConfig(
    dir: BasemapConfig.Dir,
    bbox: BasemapConfig.Bbox,
    tileCacheSeconds: BasemapConfig.TileCacheSeconds,
    mapMaxZoom: BasemapConfig.MapMaxZoom,
    fetchHosts: Vector[BasemapConfig.FetchHost],
    maxRequestMb: BasemapConfig.MaxRequestMb,
    vector: BasemapConfig.VectorLayer,
    terrain: BasemapConfig.Layer,
    labels: BasemapConfig.Layer,
    bathymetry: BasemapConfig.Layer
) derives ConfigReader

object BasemapConfig:
  final case class VectorLayer(
      url: Url,
      maxZoom: Layer.MaxZoom,
      attribution: Layer.Attribution,
      buildsUrl: Url,
      build: Layer.Build
  ) derives ConfigReader

  final case class Layer(url: Url, maxZoom: Layer.MaxZoom, attribution: Layer.Attribution) derives ConfigReader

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

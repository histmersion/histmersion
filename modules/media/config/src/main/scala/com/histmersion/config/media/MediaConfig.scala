package com.histmersion
package config.media

import domain.media.assets.{Bytes, Iiif}
import kernel.Newtype
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.github.iltotore.iron.constraint.any.Pure
import org.ekrich.config.Config

final case class MediaConfig(
    defaultLimit: MediaConfig.Limit,
    maxLimit: MediaConfig.Limit,
    displayPx: MediaConfig.Pixels,
    thumbPx: MediaConfig.Pixels,
    maxBytes: Bytes.Limit,
    image: Iiif.Budget
) derives ConfigReader:
  def limit(asked: Option[MediaConfig.Limit]): MediaConfig.Limit =
    MediaConfig.Limit.bound(asked, fallback = defaultLimit, maximum = maxLimit)

object MediaConfig:
  final case class Limits(assetBytes: Bytes.Limit) derives ConfigReader
  final case class Block(media: MediaConfig, limits: Limits) derives ConfigReader
  final case class Root(histmersion: Block) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, Block] =
    ConfigReader[Root].from(root.root).map(_.histmersion)

  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]:
    private[media] def bound(asked: Option[Limit], fallback: Limit, maximum: Limit): Limit =
      carry(asked.filter(n => unwrap(n) > 0).fold(unwrap(fallback))(unwrap).max(1).min(unwrap(maximum).max(1)))

  type Pixels = Pixels.T
  object Pixels extends Newtype[Int, Pure]

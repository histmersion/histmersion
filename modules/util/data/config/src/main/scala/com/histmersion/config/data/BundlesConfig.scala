package com.histmersion
package config.data

import kernel.Newtype
import kernel.boundary.config.NewtypeConfig.given
import util.data.exchange.Bundle
import util.storage.Root

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.github.iltotore.iron.constraint.any.Pure
import org.ekrich.config.Config

import java.time.Duration

final case class BundlesConfig(
    dir: Root,
    staleMinutes: BundlesConfig.Minutes,
    pageSize: Bundle.PageSize,
    chunkBytes: Bundle.Chunk,
    maxBytes: Bundle.Bytes,
    recordBytes: Bundle.Bytes,
    manifestBytes: Bundle.Bytes
) derives ConfigReader:
  def settings: Bundle.Settings = Bundle.Settings(
    dir,
    staleMinutes.duration,
    pageSize,
    chunkBytes,
    upload = maxBytes,
    record = recordBytes,
    manifest = manifestBytes
  )

object BundlesConfig:
  type Minutes = Minutes.T
  object Minutes extends Newtype[Int, Pure]:
    extension (minutes: Minutes) def duration: Duration = Duration.ofMinutes(unwrap(minutes).max(0).toLong)

  final case class Block(bundles: BundlesConfig) derives ConfigReader
  final case class RootConfig(histmersion: Block) derives ConfigReader
  def read(config: Config): Either[ConfigDecodingError, Bundle.Settings] =
    ConfigReader[RootConfig].from(config.root).map(_.histmersion.bundles.settings)

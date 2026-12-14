package com.histmersion
package config.media

import domain.media.assets.{Bytes, Iiif}
import kernel.boundary.config.NewtypeConfig.given
import util.http.Client

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

final case class CoverConfig(maxBytes: Bytes.Limit, thumbPx: Iiif.Dimension, thumbnailTimeoutSeconds: Client.Seconds)
    derives ConfigReader

object CoverConfig:
  final case class Block(media: CoverConfig) derives ConfigReader
  final case class Root(histmersion: Block) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, CoverConfig] =
    ConfigReader[Root].from(root.root).map(_.histmersion.media)

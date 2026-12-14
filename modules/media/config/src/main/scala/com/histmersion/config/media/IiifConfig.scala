package com.histmersion
package config.media

import domain.media.assets.Iiif
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.scalaland.chimney.dsl.*
import org.ekrich.config.Config

object IiifConfig:
  final case class Server(publicUrl: Iiif.PublicUrl) derives ConfigReader
  final case class Media(image: Iiif.Budget) derives ConfigReader
  final case class Block(server: Server, media: Media) derives ConfigReader
  final case class Root(histmersion: Block) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, Iiif.Settings] =
    ConfigReader[Root]
      .from(root.root)
      .map(value =>
        value.histmersion
          .into[Iiif.Settings]
          .withFieldRenamed(_.server.publicUrl, _.publicUrl)
          .withFieldRenamed(_.media.image, _.budget)
          .transform
      )

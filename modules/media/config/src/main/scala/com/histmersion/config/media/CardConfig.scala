package com.histmersion
package config.media

import domain.catalogue.places.PictureEquivalentsService
import domain.kernel.paging.Paging
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

final case class CardConfig(sameSiteKm: PictureEquivalentsService.Kilometres, cardPictures: Paging.Size)
    derives ConfigReader

object CardConfig:
  final case class Block(media: CardConfig) derives ConfigReader
  final case class Root(histmersion: Block) derives ConfigReader
  def settings(root: Config): Either[ConfigDecodingError, CardConfig] =
    ConfigReader[Root].from(root.root).map(_.histmersion.media)

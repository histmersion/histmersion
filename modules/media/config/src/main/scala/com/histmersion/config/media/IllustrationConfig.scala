package com.histmersion
package config.media

import domain.media.figures.FigurePick
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

object IllustrationConfig:
  final case class Media(illustrations: FigurePick.Rules) derives ConfigReader
  final case class Block(media: Media) derives ConfigReader
  final case class Root(histmersion: Block) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, FigurePick.Rules] =
    ConfigReader[Root].from(root.root).map(_.histmersion.media.illustrations)

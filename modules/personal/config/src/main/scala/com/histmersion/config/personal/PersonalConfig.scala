package com.histmersion.config.personal

import com.histmersion.domain.kernel.paging.Paging
import com.histmersion.domain.personal.Note
import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

final case class PersonalConfig(listLimit: Paging.Size, noteLength: Note.Length) derives ConfigReader

object PersonalConfig:
  final case class Block(personal: PersonalConfig) derives ConfigReader

  final case class Root(histmersion: Block) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, PersonalConfig] =
    ConfigReader[Root].from(root.root).map(_.histmersion.personal)

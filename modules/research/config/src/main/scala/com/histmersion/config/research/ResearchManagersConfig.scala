package com.histmersion
package config.research

import domain.research.workflows.{ReviewManagerPolicy, SeedManagerKind}

import hearth.kindlings.sconfigderivation.ConfigDecodingError
import org.ekrich.config.Config

final case class ResearchManagersConfig(review: ReviewManagerPolicy.Settings, seed: SeedManagerKind.Settings)
    derives CanEqual

object ResearchManagersConfig:
  def read(root: Config): Either[ConfigDecodingError, ResearchManagersConfig] =
    for
      review <- ReviewManagerConfig.read(root)
      seed <- SeedManagerConfig.read(root)
    yield ResearchManagersConfig(review, seed)

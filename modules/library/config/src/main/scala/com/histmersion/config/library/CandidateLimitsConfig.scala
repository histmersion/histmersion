package com.histmersion.config.library

import com.histmersion.domain.kernel.paging.Paging
import com.histmersion.domain.library.acquisition.CandidateService
import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

final case class CandidateLimitsConfig(search: Paging.Size, maxPage: Paging.Size) derives ConfigReader:
  def limits: CandidateService.Limits = CandidateService.Limits(defaultSize = search, maximum = maxPage)

object CandidateLimitsConfig:
  def settings(root: Config): Either[ConfigDecodingError, CandidateLimitsConfig] =
    ConfigReader[CandidateLimitsConfig].from(root.getValue("histmersion.limits"))

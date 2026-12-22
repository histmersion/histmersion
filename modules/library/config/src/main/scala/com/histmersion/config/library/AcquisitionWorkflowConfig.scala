package com.histmersion
package config.library

import domain.automation.models.ModelStep
import domain.library.acquisition.Scholarly
import domain.library.workflows.AcquisitionSweep
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

import java.time.Duration

final case class AcquisitionWorkflowConfig(
    discoverPerQuery: DiscoveryConfig.Count,
    sweepCandidates: DiscoveryConfig.Count
) derives ConfigReader:
  def settings(steps: ModelStep.Limits, limit: Duration): AcquisitionSweep.Settings = AcquisitionSweep.Settings(
    AcquisitionSweep.Bounds(
      candidates = AcquisitionSweep.Limit.lift.carried(sweepCandidates),
      authors = AcquisitionSweep.Limit(4),
      abstractChars = AcquisitionSweep.Limit(600)
    ),
    Scholarly.Limit.lift.carried(discoverPerQuery),
    steps,
    limit
  )

object AcquisitionWorkflowConfig:
  def settings(
      root: Config,
      steps: ModelStep.Limits,
      limit: Duration
  ): Either[ConfigDecodingError, AcquisitionSweep.Settings] =
    ConfigReader[AcquisitionWorkflowConfig]
      .from(root.getValue("histmersion.agents.scheduler"))
      .map(_.settings(steps, limit))

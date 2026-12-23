package com.histmersion
package domain.automation.agents

import domain.automation.models.{Chain, ModelPicker, ModelRef, ModelSettings, ModelSettingsService}
import domain.kernel.problem.Problems
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector
import util.runtime.Live

import scala.caps.SharedCapability

final class RunSelection(
    saved: ModelSettingsService,
    defaults: Live[ModelSettings.Defaults],
    picker: ModelPicker,
    options: RunOptions.Reader
) extends SharedCapability:
  def forRole(role: AgentRole): Either[Problems, ModelRef] =
    for
      settings <- saved.saved
      chain <- settings.chain(role, defaults.current).value
      picked <- picker.pick(chain, settings.fallthroughOf(role, defaults.current).value)
      model <- picked.choice match
        case Chain.Choice.Picked(model, _)           => Right(model)
        case Chain.Choice.Unusable(passed)           => Left(RunSelection.unpicked(role, passed))
        case Chain.Choice.Exhausted(passed, _, _, _) => Left(RunSelection.unpicked(role, passed))
    yield model

  def forRun(record: RunService.Record, role: AgentRole): Either[RunSteps.Halt, RunSelection.Selected] =
    for
      params <- options.read(record.row.params).left.map(RunSteps.Halt.Fail(_))
      settings <- saved.saved.left.map(RunSteps.Halt.Pause(_))
      overrideModel <- params.model(role) match
        case Some(ref) => Right(Some(ref))
        case None      =>
          record.row.specification.model match
            case Some(ref) =>
              Chain.Spec
                .chain(Chain.Spec.lift.carried(ref))
                .left
                .map(RunSteps.Halt.Fail(_))
                .map(Some(_))
            case None => Right(None)
      chain <- overrideModel
        .fold(settings.chain(role, defaults.current).value)(Right(_))
        .left
        .map(RunSteps.Halt.Fail(_))
      picked <- picker
        .pick(chain, settings.fallthroughOf(role, defaults.current).value)
        .left
        .map(RunSteps.Halt.Pause(_))
      selected <- picked.choice match
        case Chain.Choice.Picked(model, passed) => Right(RunSelection.Selected(model, params, passed))
        case Chain.Choice.Unusable(passed)      => Left(RunSteps.Halt.Fail(RunSelection.unpicked(role, passed)))
        case Chain.Choice.Exhausted(passed, frees, _, _) =>
          Left(
            RunSteps.Halt.Pause(
              RunSelection.unpicked(role, passed),
              resumeAt = frees.map(value => RunJobs.Stamp.lift.carried(value.at))
            )
          )
    yield selected

object RunSelection:
  final case class Selected(model: ModelRef, options: RunOptions, passed: Vector[Chain.Passed])

  private def unpicked(role: AgentRole, passed: Vector[Chain.Passed]): Problems =
    NonEmptyVector
      .from(passed.flatMap(_.why match
        case Chain.Why.Unready(problems)     => problems.toVector
        case Chain.Why.Unavailable(problems) => problems.toVector
        case Chain.Why.Exhausted(problems)   => problems.toVector
        case Chain.Why.PlanOnly              => Vector.empty))
      .getOrElse(NonEmptyVector.one(RunOptions.Refused.NoModel(role)))

package com.histmersion
package domain.automation.agents

import domain.automation.models.{Billing, Chain, ModelPicker, ModelRef, ModelSettings, ModelSettingsService, Spending}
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
) extends RunSelection.Attempts,
      RunAdmission.Models:
  def usable(request: RunService.Request, role: AgentRole, options: RunOptions): Either[Problems, Unit] =
    for
      settings <- saved.saved
      chain <- options.model(role) match
        case Some(chosen) => Right(chosen)
        case None         =>
          request.specification.model.fold(settings.chain(role, defaults.current).value)(ref =>
            Chain.Spec.chain(Chain.Spec.lift.carried(ref))
          )
      viewed <- picker.view(chain, settings.fallthroughOf(role, defaults.current).value)
      _ <- viewed.choice match
        case Chain.Choice.Picked(_, _) | Chain.Choice.Exhausted(_, _, _, _) => Right(())
        case Chain.Choice.Unusable(passed)                                  => Left(RunSelection.unpicked(role, passed))
    yield ()

  def viewed(role: AgentRole, chosen: Option[Chain]): Either[Problems, RunSelection.Viewed] =
    for
      settings <- saved.saved
      chain <- chosen.fold(settings.chain(role, defaults.current).value)(Right(_))
      viewed <- picker.view(chain, settings.fallthroughOf(role, defaults.current).value)
      found <- viewed.choice match
        case Chain.Choice.Picked(model, _) => picker.billing(model).map(RunSelection.Viewed.Picked(_))
        case Chain.Choice.Unusable(_) | Chain.Choice.Exhausted(_, _, _, _) => Right(RunSelection.Viewed.Starved)
    yield found

  def next(
      record: RunService.Record,
      role: AgentRole,
      original: ModelRef,
      blocked: Map[ModelRef, Chain.Standing.Exhausted]
  ): Either[RunSteps.Halt, RunSelection.Chosen] =
    selected(record, role, blocked).map(value => RunSelection.Chosen(value.model, value.passed))

  def limited(ref: ModelRef, problems: Problems): Either[Problems, Option[Chain.Standing.Exhausted]] =
    picker.limited(ref, problems)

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
    selected(record, role, Map.empty)

  private def selected(
      record: RunService.Record,
      role: AgentRole,
      blocked: Map[ModelRef, Chain.Standing.Exhausted]
  ): Either[RunSteps.Halt, RunSelection.Selected] =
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
        .pick(chain, settings.fallthroughOf(role, defaults.current).value, blocked)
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
  enum Viewed derives CanEqual:
    case Picked(billing: Billing)
    case Starved

  final case class Selected(model: ModelRef, options: RunOptions, passed: Vector[Chain.Passed])
  final case class Chosen(model: ModelRef, passed: Vector[Chain.Passed])

  trait Attempts extends SharedCapability:
    def next(
        record: RunService.Record,
        role: AgentRole,
        original: ModelRef,
        blocked: Map[ModelRef, Chain.Standing.Exhausted]
    ): Either[RunSteps.Halt, Chosen]
    def limited(ref: ModelRef, problems: Problems): Either[Problems, Option[Chain.Standing.Exhausted]]

  def single: Attempts = new Attempts:
    def next(
        record: RunService.Record,
        role: AgentRole,
        original: ModelRef,
        blocked: Map[ModelRef, Chain.Standing.Exhausted]
    ): Either[RunSteps.Halt, Chosen] = Right(Chosen(original, Vector.empty))
    def limited(ref: ModelRef, problems: Problems): Either[Problems, Option[Chain.Standing.Exhausted]] = Right(None)

  def unconfigured: Attempts = new Attempts:
    def next(
        record: RunService.Record,
        role: AgentRole,
        original: ModelRef,
        blocked: Map[ModelRef, Chain.Standing.Exhausted]
    ): Either[RunSteps.Halt, Chosen] = Left(RunSteps.Halt.Pause(NonEmptyVector.one(Spending.Problem.Unconfigured)))
    def limited(ref: ModelRef, problems: Problems): Either[Problems, Option[Chain.Standing.Exhausted]] =
      Left(NonEmptyVector.one(Spending.Problem.Unconfigured))

  private def unpicked(role: AgentRole, passed: Vector[Chain.Passed]): Problems =
    NonEmptyVector
      .from(passed.flatMap(_.why match
        case Chain.Why.Unready(problems)     => problems.toVector
        case Chain.Why.Unavailable(problems) => problems.toVector
        case Chain.Why.Exhausted(problems)   => problems.toVector
        case Chain.Why.PlanOnly              => Vector.empty))
      .getOrElse(NonEmptyVector.one(RunOptions.Refused.NoModel(role)))

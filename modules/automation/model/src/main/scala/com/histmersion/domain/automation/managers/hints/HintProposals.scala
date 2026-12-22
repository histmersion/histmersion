package com.histmersion
package domain.automation.managers.hints

import domain.automation.agents.RunSteps
import domain.automation.managers.Manager
import domain.automation.workflows.ManagerKindDefinition
import domain.kernel.problem.Problems
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

object HintProposals:
  final case class Answer(
      action: Manager.Hint.Effect.Action,
      why: Why,
      targets: Vector[Manager.Hint.Effect.Target],
      tag: Option[Manager.Hint.Effect.Tag],
      until: Option[Manager.Item.Hold.Until],
      untilSource: Option[Manager.Item.Hold.Source],
      priority: Option[Manager.Item.Priority],
      settings: Vector[Manager.Config.Spec]
  ) derives CanEqual

  final case class Proposed(effect: Option[Manager.Hint.Effect], why: Why, dropped: Vector[Why]) derives CanEqual

  type Why = Why.T
  object Why extends Newtype[String, Pure]:
    def none: Why = Why("")
    private[hints] def of(raw: String): Why = carry(raw)
    private[hints] def text(why: Why): String = unwrap(why)

  def check(
      answer: Answer,
      kind: ManagerKindDefinition,
      known: Set[Manager.Item.Target],
      item: Option[Manager.Item.Target],
      round: RunSteps.Round,
      shown: Problems -> Why
  ): Either[RunSteps.Feedback, Proposed] =
    val asked = answer.targets.flatMap(Manager.Hint.Effect.Target.trimmed).distinct
    val (good, unknown) = asked.partition(target => known.contains(Manager.Item.Target.lift.rewrapped(target)))
    val dropped = Option.when(unknown.nonEmpty && round == RunSteps.Round.Last)(
      Why.of(s"dropped, not among the manager's items: ${unknown.map(Text.of).mkString(", ")}")
    )
    def failed(why: Why): Either[RunSteps.Feedback, Proposed] =
      if round == RunSteps.Round.Last then
        Right(Proposed(None, answer.why, Vector(Why.of(s"nothing proposed: ${Why.text(why)}"))))
      else Left(RunSteps.Feedback.lift.carried(why))
    if Manager.Hint.Effect.Action.none(answer.action) then Right(Proposed(None, answer.why, Vector.empty))
    else if unknown.nonEmpty && round == RunSteps.Round.More then
      failed(Why.of(s"name only the listed items; not listed: ${unknown.map(Text.of).mkString(", ")}"))
    else
      val config: Either[Problems, Option[Manager.Config]] =
        if answer.settings.isEmpty then Right(None)
        else Manager.Config.parsed(answer.settings).map(Some(_))
      config match
        case Left(problems)  => failed(shown(problems))
        case Right(settings) =>
          val effect = Manager.Hint.Effect(
            action = answer.action,
            targets = good,
            tag = answer.tag,
            topic = None,
            goal = None,
            until = answer.until,
            untilSource = answer.untilSource,
            priority = answer.priority,
            config = settings
          )
          HintEffect.checked(effect, HintEffect.By.Model, kind, item) match
            case Left(problems) => failed(shown(problems))
            case Right(checked) => Right(Proposed(Some(checked), answer.why, dropped.toVector))

  private object Text extends Newtype[String, Pure]:
    private[HintProposals] def of(target: Manager.Hint.Effect.Target): String = unwrap(lift.carried(target))

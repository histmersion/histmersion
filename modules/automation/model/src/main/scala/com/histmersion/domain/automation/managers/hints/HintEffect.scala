package com.histmersion
package domain.automation.managers.hints

import domain.automation.managers.Manager
import domain.automation.subjects.Goal
import domain.automation.workflows.ManagerKindDefinition
import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

object HintEffect:
  enum By derives CanEqual:
    case Person, Model

  final case class Facet(
      tags: Vector[Manager.Hint.Effect.Tag],
      topics: Vector[Manager.Hint.Effect.Topic],
      goals: Vector[Goal.Slug]
  ) derives CanEqual

  trait Facets:
    def of(targets: Vector[Manager.Item.Target]): Either[Problems, Map[Manager.Item.Target, Facet]]

  object Facets:
    def none: Facets = new Facets:
      def of(targets: Vector[Manager.Item.Target]): Either[Problems, Map[Manager.Item.Target, Facet]] = Right(Map.empty)

  enum Refused extends Problem derives CanEqual:
    case Action(action: Manager.Hint.Effect.Action, allowed: Vector[Manager.Hint.Effect.Verb])
    case ConfigByPerson
    case NoSettings
    case Settings(kind: ManagerKindDefinition.Kind, keys: Vector[ManagerKindDefinition.SettingKey])
    case NoTargets
    case NoUntil
    case Unreadable(until: Manager.Item.Hold.Until)
    case PriorityOutside(priority: Manager.Item.Priority)
    case Retired(hint: Manager.Hint.Id)
    case Elsewhere(hint: Manager.Hint.Id, manager: Manager.Id)

    def outcome: Outcome = this match
      case Retired(_)      => Outcome.Conflict
      case Elsewhere(_, _) => Outcome.NotFound
      case Action(_, _) | ConfigByPerson | NoSettings | Settings(_, _) | NoTargets | NoUntil | Unreadable(_) |
          PriorityOutside(_) =>
        Outcome.Usage

  enum Step derives CanEqual:
    case Raise(item: Manager.Item, priority: Manager.Item.Priority)
    case Add(target: Manager.Item.Target, priority: Manager.Item.Priority, hold: Option[Manager.Item.Hold])
    case Hold(item: Manager.Item, hold: Manager.Item.Hold)
    case Skip(item: Manager.Item)
    case Configure(config: Manager.Config)

  def checked(
      effect: Manager.Hint.Effect,
      by: By,
      kind: ManagerKindDefinition,
      item: Option[Manager.Item.Target]
  ): Either[Problems, Manager.Hint.Effect] =
    val allowed = by match
      case By.Person => Manager.Hint.Effect.Verb.person
      case By.Model  => Manager.Hint.Effect.Verb.proposable
    val targets = (effect.targets.flatMap(Manager.Hint.Effect.Target.trimmed) ++
      item.map(Manager.Hint.Effect.Target.lift.rewrapped(_))).distinct
    Manager.Hint.Effect.Verb.read(effect.action).filter(allowed.contains) match
      case None if by == By.Person && Manager.Hint.Effect.Verb.read(effect.action).nonEmpty =>
        refused(Refused.ConfigByPerson)
      case None                                  => refused(Refused.Action(effect.action, allowed))
      case Some(Manager.Hint.Effect.Verb.Config) =>
        effect.config.filter(config => Manager.Config.keys(config).nonEmpty) match
          case None         => refused(Refused.NoSettings)
          case Some(config) =>
            val foreign = Manager.Config.keys(config).filterNot(kind.settingsKeys.contains)
            if foreign.nonEmpty then refused(Refused.Settings(kind.kind, foreign))
            else
              Right(
                Manager.Hint.Effect(
                  action = Manager.Hint.Effect.Verb.Config.action,
                  targets = Vector.empty,
                  tag = None,
                  topic = None,
                  goal = None,
                  until = None,
                  untilSource = None,
                  priority = None,
                  config = Some(config)
                )
              )
      case Some(verb) =>
        val problems = Vector(
          Option.when(targets.isEmpty && effect.tag.isEmpty && effect.topic.isEmpty && effect.goal.isEmpty)(
            Refused.NoTargets
          ),
          Option.when(verb == Manager.Hint.Effect.Verb.Hold && effect.until.isEmpty && effect.untilSource.isEmpty)(
            Refused.NoUntil
          ),
          effect.until.filterNot(Manager.Item.Hold.Until.readable).map(Refused.Unreadable(_)),
          effect.priority
            .filterNot(priority =>
              Manager.Item.Priority.within(priority = priority, most = Manager.Item.Priority.mostHinted)
            )
            .map(Refused.PriorityOutside(_))
        ).flatten
        NonEmptyVector
          .from(problems)
          .fold[Either[Problems, Manager.Hint.Effect]](
            Right(
              Manager.Hint.Effect(
                action = verb.action,
                targets = targets,
                tag = effect.tag,
                topic = effect.topic,
                goal = effect.goal,
                until = effect.until.filter(_ => verb == Manager.Hint.Effect.Verb.Hold),
                untilSource = effect.untilSource.filter(_ => verb == Manager.Hint.Effect.Verb.Hold),
                priority = effect.priority.filter(_ => verb == Manager.Hint.Effect.Verb.Prioritise),
                config = None
              )
            )
          )(found => Left(found))

  private[hints] def matches(effect: Manager.Hint.Effect, target: Manager.Item.Target, facet: Option[Facet]): Boolean =
    effect.targets.contains(Manager.Hint.Effect.Target.lift.rewrapped(target)) || facet.exists { found =>
      effect.tag.exists(tag => found.tags.exists(other => Manager.Hint.Effect.Tag.same(one = tag, other = other))) ||
      effect.topic.exists(topic =>
        found.topics.exists(other => Manager.Hint.Effect.Topic.same(one = topic, other = other))
      ) ||
      effect.goal.exists(found.goals.contains)
    }

  def boosted(
      base: Manager.Item.Priority,
      target: Manager.Item.Target,
      facet: Option[Facet],
      standing: Vector[Manager.Hint]
  ): Manager.Item.Priority =
    standing
      .flatMap(_.effect)
      .filter(effect =>
        Manager.Hint.Effect.Verb.read(effect.action).contains(Manager.Hint.Effect.Verb.Prioritise) &&
          matches(effect, target, facet)
      )
      .map(_.priority.getOrElse(Manager.Item.Priority.hinted))
      .foldLeft(base)((priority, hinted) => Manager.Item.Priority.greater(one = priority, other = hinted))

  def steps(
      effect: Manager.Hint.Effect,
      hint: Manager.Hint,
      open: Vector[Manager.Item],
      facets: Map[Manager.Item.Target, Facet]
  ): Vector[Step] =
    val named = effect.targets.map(Manager.Item.Target.lift.rewrapped(_)).distinct
    val matched = open.filter(item => matches(effect, item.target, facets.get(item.target))).sortBy(_.id)
    val fresh = named.filterNot(target => open.exists(_.target == target))
    Manager.Hint.Effect.Verb.read(effect.action) match
      case Some(Manager.Hint.Effect.Verb.Prioritise) =>
        val priority = effect.priority.getOrElse(Manager.Item.Priority.hinted)
        matched.map(item => Step.Raise(item, Manager.Item.Priority.greater(one = item.priority, other = priority))) ++
          fresh.map(Step.Add(_, priority, None))
      case Some(Manager.Hint.Effect.Verb.Hold) =>
        val hold = held(effect, hint)
        matched.map(Step.Hold(_, hold)) ++ fresh.map(target => Step.Add(target, Manager.Item.Priority.none, Some(hold)))
      case Some(Manager.Hint.Effect.Verb.Skip)   => matched.map(Step.Skip(_))
      case Some(Manager.Hint.Effect.Verb.Config) => effect.config.toVector.map(Step.Configure(_))
      case None                                  => Vector.empty

  private def held(effect: Manager.Hint.Effect, hint: Manager.Hint): Manager.Item.Hold =
    Manager.Item.Hold(
      until = effect.until,
      untilSource = effect.untilSource,
      reason = Words.reason(hint),
      hint = Some(hint.id),
      untilApproval = None,
      focus = None
    )

  private def refused[A](problem: Refused): Either[Problems, A] = Left(NonEmptyVector.one(problem))

  private object Words extends Newtype[String, Pure]:
    private[HintEffect] def reason(hint: Manager.Hint): Manager.Item.Hold.Reason =
      Manager.Item.Hold.Reason.lift.carried(
        carry(s"hint #${Number.text(hint.id)}: ${unwrap(lift.carried(hint.text)).take(200)}")
      )

  private object Number extends Newtype[Long, Pure]:
    private[HintEffect] def text(id: Manager.Hint.Id): String = unwrap(lift.carried(id)).toString

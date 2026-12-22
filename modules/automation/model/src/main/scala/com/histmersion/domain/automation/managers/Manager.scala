package com.histmersion
package domain.automation.managers

import domain.automation.agents.AgentRole
import domain.automation.models.ModelRef
import domain.automation.subjects.{Approval, Goal}
import domain.automation.verified.managers.{Backoff, ItemPhase}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.time.Duration

object Manager:
  type Id = Id.T
  object Id extends Newtype[String, Pure]

  enum State(val wire: State.Wire) derives CanEqual:
    case Active extends State(State.Wire("active"))
    case Paused extends State(State.Wire("paused"))
    case Stopped extends State(State.Wire("stopped"))

  object State:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]

    def read(wire: Wire): Option[State] = values.find(_.wire == wire)

  final case class Config(
      maxRuns: Option[Config.Count],
      maxOpen: Option[Config.Count],
      rounds: Option[Config.Count],
      maxRunsPerArticle: Option[Config.Count],
      noProgressRuns: Option[Config.Count],
      reopenLimit: Option[Config.Count],
      cooldownMinutes: Option[Config.Minutes],
      lowWater: Option[Config.Count],
      refillBatch: Option[Config.Count],
      maxFailures: Option[Config.Count],
      budgetUsd: Option[Config.Usd],
      includeTags: Option[Vector[Config.Tag]],
      includeGoal: Option[Goal.Slug],
      models: Option[Vector[Config.Override]],
      staleAfterDays: Option[Config.Days],
      inferFilter: Option[Config.Flag],
      minSources: Option[Config.Count],
      maxArticles: Option[Config.Count],
      sweeps: Option[Vector[Config.Sweep]],
      autoIngest: Option[Config.Flag],
      autoIngestPerDay: Option[Config.Count],
      dailyUsd: Option[Config.Usd],
      autoApprove: Option[Config.Flag],
      extendMinNew: Option[Config.Count]
  ) derives CanEqual

  object Config:
    type Count = Count.T
    object Count extends Newtype[Int, Pure]:
      def counted(count: Count): BigInt = BigInt(unwrap(count))
    type Minutes = Minutes.T
    object Minutes extends Newtype[Int, Pure]:
      def counted(minutes: Minutes): BigInt = BigInt(unwrap(minutes))
    type Days = Days.T
    object Days extends Newtype[Int, Pure]
    type Usd = Usd.T
    object Usd extends Newtype[Double, Pure]
    type Tag = Tag.T
    object Tag extends Newtype[String, Pure]
    type Flag = Flag.T
    object Flag extends Newtype[Boolean, Pure]
    type Sweep = Sweep.T
    object Sweep extends Newtype[String, Pure]

    final case class Override(role: AgentRole.Name, model: ModelRef.Wire) derives CanEqual

    def empty: Config = Config(
      maxRuns = None,
      maxOpen = None,
      rounds = None,
      maxRunsPerArticle = None,
      noProgressRuns = None,
      reopenLimit = None,
      cooldownMinutes = None,
      lowWater = None,
      refillBatch = None,
      maxFailures = None,
      budgetUsd = None,
      includeTags = None,
      includeGoal = None,
      models = None,
      staleAfterDays = None,
      inferFilter = None,
      minSources = None,
      maxArticles = None,
      sweeps = None,
      autoIngest = None,
      autoIngestPerDay = None,
      dailyUsd = None,
      autoApprove = None,
      extendMinNew = None
    )

  final case class Retries(base: Config.Minutes, cap: Config.Minutes, maxFailures: Config.Count) derives CanEqual:
    def delay(failures: Item.Failures): Duration =
      Duration.ofMinutes(
        Backoff
          .delay(
            base = Config.Minutes.counted(base),
            cap = Config.Minutes.counted(cap),
            failures = Item.Failures.counted(failures)
          )
          .toLong
      )

    def after(failed: Item.Failures): Retries.Next =
      val counted = Item.Failures.next(failed)
      if Backoff.stops(failures = Item.Failures.counted(counted), maxFailures = Config.Count.counted(maxFailures))
      then Retries.Next.Stop(counted)
      else Retries.Next.Retry(counted, delay(counted))

  object Retries:
    enum Next derives CanEqual:
      case Retry(failures: Item.Failures, after: Duration)
      case Stop(failures: Item.Failures)

  object Item:
    type Id = Id.T
    object Id extends Newtype[Long, Pure]

    type Priority = Priority.T
    object Priority extends Newtype[Int, Pure]

    type Attempts = Attempts.T
    object Attempts extends Newtype[Int, Pure]

    type Failures = Failures.T
    object Failures extends Newtype[Int, Pure]:
      def none: Failures = Failures(0)
      def counted(failures: Failures): BigInt = BigInt(unwrap(failures))
      def next(failures: Failures): Failures = carry(unwrap(failures).max(0) + 1)

    enum Status(val phase: ItemPhase, val wire: Status.Wire) derives CanEqual:
      case Pending extends Status(ItemPhase.Pending, Status.Wire("pending"))
      case Held extends Status(ItemPhase.Held, Status.Wire("held"))
      case Active extends Status(ItemPhase.Active, Status.Wire("active"))
      case Done extends Status(ItemPhase.Done, Status.Wire("done"))
      case Stopped extends Status(ItemPhase.Stopped, Status.Wire("stopped"))
      case Failed extends Status(ItemPhase.Failed, Status.Wire("failed"))
      case Cancelled extends Status(ItemPhase.Cancelled, Status.Wire("cancelled"))

    object Status:
      type Wire = Wire.T
      object Wire extends Newtype[String, Pure]

      enum Move derives CanEqual:
        case Proceed, Reopen

      def read(wire: Wire): Option[Status] = values.find(_.wire == wire)

      private[automation] def settled(status: Status): Boolean = ItemPhase.terminal(status.phase)

      def moved(current: Status, expected: Status, to: Status, move: Move): Option[Status] =
        Option.when(
          ItemPhase.swaps(
            current = current.phase,
            expected = expected.phase,
            to = to.phase,
            reopen = move == Move.Reopen
          )
        )(to)

      private[automation] def dispatchable(
          status: Status,
          due: Boolean,
          managerActive: Boolean,
          held: Boolean
      ): Boolean =
        ItemPhase.dispatchable(phase = status.phase, due = due, managerActive = managerActive, held = held)

    type State = State.T
    object State extends Newtype[String, Pure]:
      def empty: State = State("{}")

    type StateKey = StateKey.T
    object StateKey extends Newtype[String, Pure]

    final case class Hold(
        until: Option[Hold.Until],
        untilSource: Option[Hold.Source],
        reason: Hold.Reason,
        hint: Option[Hint.Id],
        untilApproval: Option[Approval.Id],
        focus: Option[Hold.Focus]
    ) derives CanEqual

    object Hold:
      type Until = Until.T
      object Until extends Newtype[String, Pure]
      type Source = Source.T
      object Source extends Newtype[String, Pure]
      type Reason = Reason.T
      object Reason extends Newtype[String, Pure]
      type Focus = Focus.T
      object Focus extends Newtype[String, Pure]

  object Hint:
    type Id = Id.T
    object Id extends Newtype[Long, Pure]

    final case class Effect(
        action: Effect.Action,
        targets: Vector[Effect.Target],
        tag: Option[Effect.Tag],
        topic: Option[Effect.Topic],
        goal: Option[Goal.Slug],
        until: Option[Item.Hold.Until],
        untilSource: Option[Item.Hold.Source],
        priority: Option[Item.Priority],
        config: Option[Config]
    ) derives CanEqual

    object Effect:
      type Action = Action.T
      object Action extends Newtype[String, Pure]
      type Target = Target.T
      object Target extends Newtype[String, Pure]
      type Tag = Tag.T
      object Tag extends Newtype[String, Pure]
      type Topic = Topic.T
      object Topic extends Newtype[String, Pure]

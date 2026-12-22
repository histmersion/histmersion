package com.histmersion
package domain.automation.managers

import domain.automation.agents.AgentRole
import domain.automation.models.ModelRef
import domain.automation.subjects.{Approval, Goal}
import domain.automation.verified.managers.{Backoff, ItemPhase}
import domain.automation.workflows.ManagerKindDefinition
import domain.kernel.creator.Creator
import domain.kernel.entity.Id as EntityId
import kernel.Newtype
import util.jobs.RunJobs

import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, Duration, Instant, LocalDate, ZoneOffset}
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit

final case class Manager(
    id: Manager.Id,
    kind: ManagerKindDefinition.Kind,
    goal: Option[Goal.Slug],
    state: Manager.State,
    pauseRuns: Manager.PauseRuns,
    config: Manager.Config,
    status: Option[Manager.StatusLine],
    cron: Option[Cron.Text],
    nextTick: Option[Cron.Time],
    created: Manager.Time,
    updated: Manager.Time,
    creator: Creator
) derives CanEqual

object Manager:
  type Id = Id.T
  object Id extends Newtype[String, Pure]

  type PauseRuns = PauseRuns.T
  object PauseRuns extends Newtype[Boolean, Pure]

  type StatusLine = StatusLine.T
  object StatusLine extends Newtype[String, Pure]

  type Time = Time.T
  object Time extends Newtype[Instant, Pure]:
    def at(clock: Clock): Time = carry(clock.instant())
    private[automation] def stamped(instant: Instant): Time = carry(instant)
    private[automation] def before(time: Time, period: Duration): Time = carry(unwrap(time).minus(period))
    def firing(time: Time): Cron.Time = Cron.Time.lift.rewrapped(time)
    def of(firing: Cron.Time): Time = lift.rewrapped(firing)
    def dayStart(time: Time): Time = carry(unwrap(time).truncatedTo(ChronoUnit.DAYS))
    def after(time: Time, delay: Duration): Time = carry(unwrap(time).plus(delay))
    private[automation] def due(time: Time, now: Time): Boolean = !unwrap(time).isAfter(unwrap(now))
    given Ordering[Time] = Ordering.by[Time, Instant](unwrap)

  final case class Event(
      id: Event.Id,
      manager: Id,
      item: Option[Item.Id],
      run: Option[EntityId[RunJobs.Row]],
      at: Time,
      kind: Event.Kind,
      text: Event.Text
  ) derives CanEqual

  object Event:
    type Id = Id.T
    object Id extends Newtype[Long, Pure]:
      private[automation] def next(id: Id): Id = carry(unwrap(id) + 1)
      def first: Id = Id(1L)

    type Text = Text.T
    object Text extends Newtype[String, Pure]

    type Limit = Limit.T
    object Limit extends Newtype[Int, Pure]:
      private[automation] def count(limit: Limit): Int = unwrap(limit).max(0)

    enum Kind(val wire: Kind.Wire) derives CanEqual:
      case Started extends Kind(Kind.Wire("started"))
      case Settled extends Kind(Kind.Wire("settled"))
      case Evaluated extends Kind(Kind.Wire("evaluated"))
      case Stopped extends Kind(Kind.Wire("stopped"))
      case Escalated extends Kind(Kind.Wire("escalated"))
      case Held extends Kind(Kind.Wire("held"))
      case Hinted extends Kind(Kind.Wire("hint"))
      case Paused extends Kind(Kind.Wire("paused"))
      case Stall extends Kind(Kind.Wire("stall"))
      case Starved extends Kind(Kind.Wire("starved"))
      case Swept extends Kind(Kind.Wire("swept"))
      case Ingested extends Kind(Kind.Wire("ingested"))
      case Fired extends Kind(Kind.Wire("cron"))
      case Migrated extends Kind(Kind.Wire("migrated"))
      case Approval extends Kind(Kind.Wire("approval"))
      case Autopilot extends Kind(Kind.Wire("autopilot"))

    object Kind:
      type Wire = Wire.T
      object Wire extends Newtype[String, Pure]

      def read(wire: Wire): Option[Kind] = values.find(_.wire == wire)

    final case class Written(
        manager: Manager.Id,
        item: Option[Item.Id],
        run: Option[EntityId[RunJobs.Row]],
        kind: Kind,
        text: Text
    ) derives CanEqual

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

  final case class Item(
      id: Item.Id,
      manager: Id,
      kind: ManagerKindDefinition.Item,
      target: Item.Target,
      status: Item.Status,
      priority: Item.Priority,
      attempts: Item.Attempts,
      failures: Item.Failures,
      run: Option[EntityId[RunJobs.Row]],
      evaluated: Option[EntityId[RunJobs.Row]],
      notBefore: Option[Time],
      hold: Option[Item.Hold],
      state: Item.State,
      outcome: Option[Item.Outcome],
      origin: Item.Origin,
      created: Time,
      updated: Time
  ) derives CanEqual

  object Item:
    final case class Key(manager: Manager.Id, kind: ManagerKindDefinition.Item, target: Target) derives CanEqual

    final case class Added(key: Key, priority: Priority, notBefore: Option[Time], state: State, origin: Origin)
        derives CanEqual

    final case class Change(
        status: Status,
        run: Option[EntityId[RunJobs.Row]],
        evaluated: Option[EntityId[RunJobs.Row]],
        notBefore: Option[Time],
        hold: Option[Hold],
        state: State,
        outcome: Option[Outcome],
        attempts: Attempts,
        failures: Failures,
        priority: Priority
    ) derives CanEqual

    object Change:
      def of(item: Item): Change = Change(
        status = item.status,
        run = item.run,
        evaluated = item.evaluated,
        notBefore = item.notBefore,
        hold = item.hold,
        state = item.state,
        outcome = item.outcome,
        attempts = item.attempts,
        failures = item.failures,
        priority = item.priority
      )

    type Target = Target.T
    object Target extends Newtype[String, Pure]

    type Outcome = Outcome.T
    object Outcome extends Newtype[String, Pure]

    enum Origin(val wire: Origin.Wire) derives CanEqual:
      case Selection extends Origin(Origin.Wire("selection"))
      case Person extends Origin(Origin.Wire("person"))
      case Chain extends Origin(Origin.Wire("chain"))
      case Hint extends Origin(Origin.Wire("hint"))
      case Ingest extends Origin(Origin.Wire("ingest"))
      case Cron extends Origin(Origin.Wire("cron"))

    object Origin:
      type Wire = Wire.T
      object Wire extends Newtype[String, Pure]

      def read(wire: Wire): Option[Origin] = values.find(_.wire == wire)

    def listed: Ordering[Item] =
      Ordering.by[Item, (Int, Option[Time], Long)](item =>
        (-Priority.rank(item.priority), item.notBefore, Id.rank(item.id))
      )

    type Id = Id.T
    object Id extends Newtype[Long, Pure]:
      private[managers] def rank(id: Id): Long = unwrap(id)
      private[automation] def next(id: Id): Id = carry(unwrap(id) + 1)
      def first: Id = Id(1L)

    type Priority = Priority.T
    object Priority extends Newtype[Int, Pure]:
      private[managers] def rank(priority: Priority): Int = unwrap(priority)
      def none: Priority = Priority(0)
      def greater(one: Priority, other: Priority): Priority = if unwrap(one) >= unwrap(other) then one else other

    type Attempts = Attempts.T
    object Attempts extends Newtype[Int, Pure]:
      def none: Attempts = Attempts(0)
      def next(attempts: Attempts): Attempts = carry(unwrap(attempts).max(0) + 1)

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
      object Until extends Newtype[String, Pure]:
        private[automation] def passed(until: Until, now: Time): Boolean =
          val written = unwrap(until).trim
          val instant =
            try Some(Instant.parse(written))
            catch
              case _: DateTimeParseException =>
                try Some(LocalDate.parse(written).atStartOfDay(ZoneOffset.UTC).toInstant)
                catch case _: DateTimeParseException => None
          instant.exists(at => Time.due(time = Time.stamped(at), now = now))
      type Source = Source.T
      object Source extends Newtype[String, Pure]
      type Reason = Reason.T
      object Reason extends Newtype[String, Pure]
      type Focus = Focus.T
      object Focus extends Newtype[String, Pure]

  final case class Hint(
      id: Hint.Id,
      manager: Id,
      item: Option[Item.Id],
      text: Hint.Text,
      effect: Option[Hint.Effect],
      author: Hint.Author,
      standing: Hint.Standing,
      created: Time,
      retired: Option[Time],
      creator: Creator
  ) derives CanEqual

  object Hint:
    type Id = Id.T
    object Id extends Newtype[Long, Pure]:
      private[automation] def next(id: Id): Id = carry(unwrap(id) + 1)
      def first: Id = Id(1L)

    type Text = Text.T
    object Text extends Newtype[String, Pure]

    type Author = Author.T
    object Author extends Newtype[String, Pure]

    enum Standing derives CanEqual:
      case Standing, Once

    final case class Written(
        manager: Manager.Id,
        item: Option[Item.Id],
        text: Text,
        effect: Option[Effect],
        author: Author,
        standing: Standing
    ) derives CanEqual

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

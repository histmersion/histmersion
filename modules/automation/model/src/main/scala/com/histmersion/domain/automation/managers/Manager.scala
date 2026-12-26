package com.histmersion
package domain.automation.managers

import domain.automation.agents.{AgentRole, RunState}
import domain.automation.models.{ModelRef, Price}
import domain.automation.subjects.{Approval, Goal}
import domain.automation.verified.managers.{Backoff, ItemPhase}
import domain.automation.workflows.ManagerKindDefinition
import domain.kernel.creator.Creator
import domain.kernel.entity.Id as EntityId
import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, Duration, Instant, LocalDate, ZoneOffset}
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit
import java.util.Locale

import scala.annotation.tailrec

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
  object Id extends Newtype[String, Pure]:
    def collated: Ordering[Id] = Ordering.fromLessThan((left, right) =>
      Id.precedes(
        left = unwrap(left).codePoints().toArray.toVector,
        right = unwrap(right).codePoints().toArray.toVector,
        at = 0
      )
    )

    @tailrec private def precedes(left: Vector[Int], right: Vector[Int], at: Int): Boolean =
      if at >= right.length then false
      else if at >= left.length then true
      else if left(at) == right(at) then precedes(left = left, right = right, at = at + 1)
      else left(at) < right(at)

  type PauseRuns = PauseRuns.T
  object PauseRuns extends Newtype[Boolean, Pure]

  final case class Pace(manager: Id, open: Pace.Count, done: Pace.Count, last: Option[Time]) derives CanEqual

  object Pace:
    type Count = Count.T
    object Count extends Newtype[Int, Pure]:
      def none: Count = Count(0)
      def of(found: Iterable[?]): Count = carry(found.size)
      def total(counts: Vector[Count]): Count = carry(counts.map(unwrap).sum)
      private[automation] def number(count: Count): Int = unwrap(count)

    def of(manager: Id, items: Vector[Item], since: Time): Pace =
      val open = items.filter(item => !Item.Status.settled(item.status))
      val done = items.filter(item => item.status == Item.Status.Done && !Time.due(time = item.updated, now = since))
      val moving = items.filter(item => item.status == Item.Status.Done || item.status == Item.Status.Active)
      Pace(manager, open = Count.of(open), done = Count.of(done), last = moving.map(_.updated).maxOption)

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
    private[managers] def written(time: Time): String = unwrap(time).toString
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
      private[Config] def read(raw: String): Option[Count] = raw.toIntOption.filter(_ >= 0).map(carry)
    type Minutes = Minutes.T
    object Minutes extends Newtype[Int, Pure]:
      def counted(minutes: Minutes): BigInt = BigInt(unwrap(minutes))
      private[Config] def read(raw: String): Option[Minutes] = raw.toIntOption.filter(_ >= 0).map(carry)
    type Days = Days.T
    object Days extends Newtype[Int, Pure]:
      private[Config] def read(raw: String): Option[Days] = raw.toIntOption.filter(_ >= 0).map(carry)
    type Usd = Usd.T
    object Usd extends Newtype[Double, Pure]:
      private[Config] def read(raw: String): Option[Usd] = raw.toDoubleOption.filter(_ >= 0).map(carry)
      private[Config] def positive(usd: Usd): Boolean = unwrap(usd) > 0
      def budget(usd: Usd): RunJobs.BudgetUsd = Decimals.budget(BigDecimal(unwrap(usd)))
      def capped(usd: Usd): Option[Usd] = Option.when(positive(usd))(usd)
      def price(usd: Usd): Price.Usd = Decimals.price(BigDecimal(unwrap(usd)))
    private object Decimals extends Newtype[BigDecimal, Pure]:
      private[Config] def budget(raw: BigDecimal): RunJobs.BudgetUsd = RunJobs.BudgetUsd.lift.carried(carry(raw))
      private[Config] def price(raw: BigDecimal): Price.Usd = Price.Usd.lift.carried(carry(raw))
    type Tag = Tag.T
    object Tag extends Newtype[String, Pure]:
      private[Config] def read(raw: String): Tag = carry(raw)
    type Flag = Flag.T
    object Flag extends Newtype[Boolean, Pure]:
      private[Config] def read(raw: String): Option[Flag] = raw.toLowerCase(Locale.ROOT) match
        case "true" | "on" | "yes"  => Some(carry(raw = true))
        case "false" | "off" | "no" => Some(carry(raw = false))
        case _                      => None
    type Sweep = Sweep.T
    object Sweep extends Newtype[String, Pure]:
      private[Config] def read(raw: String): Option[Sweep] =
        Option.when(raw == "acquisition" || raw == "currency")(carry(raw))

    final case class Override(role: AgentRole.Name, model: ModelRef.Wire) derives CanEqual

    type Spec = Spec.T
    object Spec extends Newtype[String, Pure]:
      private[Config] def split(spec: Spec): Option[(String, String)] =
        unwrap(spec).split("=", 2) match
          case Array(key, value) => Some(key.trim -> value.trim)
          case _                 => None
      private[Config] def key(raw: String): ManagerKindDefinition.SettingKey =
        ManagerKindDefinition.SettingKey.lift.carried(carry(raw))
      private[Config] def text(raw: String): Spec = carry(raw)

    enum Refused extends Problem derives CanEqual:
      case Unreadable(spec: Spec)
      case Unknown(key: ManagerKindDefinition.SettingKey, known: Vector[ManagerKindDefinition.SettingKey])
      case Invalid(key: ManagerKindDefinition.SettingKey, spec: Spec)

      def outcome: Outcome = Outcome.Usage

    def specs(config: Config): Vector[Spec] =
      def counted[A](name: String, value: Option[A])(using Newtype.Lift[A, Int, Pure]): Option[Spec] =
        value.map(found => Spec.text(s"$name=${Ints.text(found)}"))
      def priced(name: String, value: Option[Usd]): Option[Spec] =
        value.map(found => Spec.text(s"$name=${Doubles.text(found)}"))
      def flagged(name: String, value: Option[Flag]): Option[Spec] =
        value.map(found => Spec.text(s"$name=${Flags.text(found)}"))
      def listed[A](name: String, value: Option[Vector[A]])(using Newtype.Lift[A, String, Pure]): Option[Spec] =
        value.map(found => Spec.text(s"$name=${found.map(Strings.text(_)).mkString(",")}"))
      Vector(
        counted("maxRuns", config.maxRuns),
        counted("maxOpen", config.maxOpen),
        counted("rounds", config.rounds),
        counted("maxRunsPerArticle", config.maxRunsPerArticle),
        counted("noProgressRuns", config.noProgressRuns),
        counted("reopenLimit", config.reopenLimit),
        counted("cooldownMinutes", config.cooldownMinutes),
        counted("lowWater", config.lowWater),
        counted("refillBatch", config.refillBatch),
        counted("maxFailures", config.maxFailures),
        priced("budgetUsd", config.budgetUsd),
        listed("includeTags", config.includeTags),
        config.includeGoal.map(goal => Spec.text(s"includeGoal=${Strings.text(goal)}")),
        config.models.map(models =>
          Spec.text(
            s"models=${models.map(found => s"${Strings.text(found.role)}=${Strings.text(found.model)}").mkString(";")}"
          )
        ),
        counted("staleAfterDays", config.staleAfterDays),
        flagged("inferFilter", config.inferFilter),
        counted("minSources", config.minSources),
        counted("maxArticles", config.maxArticles),
        listed("sweeps", config.sweeps),
        flagged("autoIngest", config.autoIngest),
        counted("autoIngestPerDay", config.autoIngestPerDay),
        priced("dailyUsd", config.dailyUsd),
        flagged("autoApprove", config.autoApprove),
        counted("extendMinNew", config.extendMinNew)
      ).flatten

    private object Ints extends Newtype[Int, Pure]:
      private[Config] def text[A](value: A)(using source: Newtype.Lift[A, Int, Pure]): String =
        unwrap(lift.carried(value)).toString
    private object Doubles extends Newtype[Double, Pure]:
      private[Config] def text(value: Usd): String = unwrap(lift.carried(value)).toString
    private object Flags extends Newtype[Boolean, Pure]:
      private[Config] def text(value: Flag): String = unwrap(lift.carried(value)).toString
    private object Strings extends Newtype[String, Pure]:
      private[Config] def text[A](value: A)(using source: Newtype.Lift[A, String, Pure]): String =
        unwrap(lift.carried(value))

    def known: Vector[ManagerKindDefinition.SettingKey] = Vector(
      "maxRuns",
      "maxOpen",
      "rounds",
      "maxRunsPerArticle",
      "noProgressRuns",
      "reopenLimit",
      "cooldownMinutes",
      "lowWater",
      "refillBatch",
      "maxFailures",
      "budgetUsd",
      "includeTags",
      "includeGoal",
      "models",
      "staleAfterDays",
      "inferFilter",
      "minSources",
      "maxArticles",
      "sweeps",
      "autoIngest",
      "autoIngestPerDay",
      "dailyUsd",
      "autoApprove",
      "extendMinNew"
    ).map(Spec.key)

    def parsed(specs: Vector[Spec]): Either[Problems, Config] =
      specs.foldLeft[Either[Problems, Config]](Right(empty)) { (before, spec) =>
        before.flatMap { config =>
          Spec.split(spec) match
            case None             => Left(NonEmptyVector.one(Refused.Unreadable(spec)))
            case Some((raw, put)) =>
              val name = camel(raw)
              val key = Spec.key(name)
              setting(config, name = name, put = put)
                .fold[Either[Problems, Config]](
                  Left(
                    NonEmptyVector.one(
                      if known.contains(key) then Refused.Invalid(key, spec) else Refused.Unknown(key, known)
                    )
                  )
                )(Right(_))
        }
      }

    private def camel(raw: String): String =
      val parts = raw.split("-").toVector.filter(_.nonEmpty)
      (parts.take(1) ++ parts.drop(1).map(_.capitalize)).mkString

    private def setting(config: Config, name: String, put: String): Option[Config] =
      def words = put.split(",").toVector.map(_.trim).filter(_.nonEmpty)
      name match
        case "maxRuns"           => Count.read(put).map(n => config.modify(_.maxRuns).setTo(Some(n)))
        case "maxOpen"           => Count.read(put).map(n => config.modify(_.maxOpen).setTo(Some(n)))
        case "rounds"            => Count.read(put).map(n => config.modify(_.rounds).setTo(Some(n)))
        case "maxRunsPerArticle" => Count.read(put).map(n => config.modify(_.maxRunsPerArticle).setTo(Some(n)))
        case "noProgressRuns"    => Count.read(put).map(n => config.modify(_.noProgressRuns).setTo(Some(n)))
        case "reopenLimit"       => Count.read(put).map(n => config.modify(_.reopenLimit).setTo(Some(n)))
        case "cooldownMinutes"   => Minutes.read(put).map(n => config.modify(_.cooldownMinutes).setTo(Some(n)))
        case "lowWater"          => Count.read(put).map(n => config.modify(_.lowWater).setTo(Some(n)))
        case "refillBatch"       => Count.read(put).map(n => config.modify(_.refillBatch).setTo(Some(n)))
        case "maxFailures"       => Count.read(put).map(n => config.modify(_.maxFailures).setTo(Some(n)))
        case "staleAfterDays"    => Days.read(put).map(n => config.modify(_.staleAfterDays).setTo(Some(n)))
        case "minSources"        => Count.read(put).map(n => config.modify(_.minSources).setTo(Some(n)))
        case "maxArticles"       => Count.read(put).map(n => config.modify(_.maxArticles).setTo(Some(n)))
        case "autoIngestPerDay"  => Count.read(put).map(n => config.modify(_.autoIngestPerDay).setTo(Some(n)))
        case "extendMinNew"      => Count.read(put).map(n => config.modify(_.extendMinNew).setTo(Some(n)))
        case "inferFilter"       => Flag.read(put).map(b => config.modify(_.inferFilter).setTo(Some(b)))
        case "autoIngest"        => Flag.read(put).map(b => config.modify(_.autoIngest).setTo(Some(b)))
        case "autoApprove"       => Flag.read(put).map(b => config.modify(_.autoApprove).setTo(Some(b)))
        case "dailyUsd"          => Usd.read(put).map(d => config.modify(_.dailyUsd).setTo(Some(d)))
        case "budgetUsd"         =>
          Usd.read(put).filter(Usd.positive).map(d => config.modify(_.budgetUsd).setTo(Some(d)))
        case "includeTags" => Some(config.modify(_.includeTags).setTo(Some(words.map(Tag.read))))
        case "includeGoal" =>
          Some(
            config
              .modify(_.includeGoal)
              .setTo(Option(put).filter(_.nonEmpty).map(raw => Goal.Slug.lift.carried(Spec.text(raw))))
          )
        case "sweeps" =>
          val sweeps = words.distinct.map(Sweep.read)
          Option.when(sweeps.forall(_.isDefined))(config.modify(_.sweeps).setTo(Some(sweeps.flatten)))
        case "models" =>
          val overrides = put.split(";").toVector.map(_.trim).filter(_.nonEmpty).map { pair =>
            pair.indexOf('=') match
              case -1 => None
              case at =>
                val role = pair.substring(0, at).trim.toLowerCase(Locale.ROOT)
                val model = pair.substring(at + 1).trim
                Option.when(role.nonEmpty && model.nonEmpty)(
                  Override(AgentRole.Name.written(role), ModelRef.Wire.lift.carried(Spec.text(model)))
                )
          }
          Option.when(overrides.forall(_.isDefined))(config.modify(_.models).setTo(Some(overrides.flatten)))
        case _ => None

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

    def keys(config: Config): Vector[ManagerKindDefinition.SettingKey] =
      Vector(
        ManagerKindDefinition.SettingKey("maxRuns") -> config.maxRuns.isDefined,
        ManagerKindDefinition.SettingKey("maxOpen") -> config.maxOpen.isDefined,
        ManagerKindDefinition.SettingKey("rounds") -> config.rounds.isDefined,
        ManagerKindDefinition.SettingKey("maxRunsPerArticle") -> config.maxRunsPerArticle.isDefined,
        ManagerKindDefinition.SettingKey("noProgressRuns") -> config.noProgressRuns.isDefined,
        ManagerKindDefinition.SettingKey("reopenLimit") -> config.reopenLimit.isDefined,
        ManagerKindDefinition.SettingKey("cooldownMinutes") -> config.cooldownMinutes.isDefined,
        ManagerKindDefinition.SettingKey("lowWater") -> config.lowWater.isDefined,
        ManagerKindDefinition.SettingKey("refillBatch") -> config.refillBatch.isDefined,
        ManagerKindDefinition.SettingKey("maxFailures") -> config.maxFailures.isDefined,
        ManagerKindDefinition.SettingKey("budgetUsd") -> config.budgetUsd.isDefined,
        ManagerKindDefinition.SettingKey("includeTags") -> config.includeTags.isDefined,
        ManagerKindDefinition.SettingKey("includeGoal") -> config.includeGoal.isDefined,
        ManagerKindDefinition.SettingKey("models") -> config.models.isDefined,
        ManagerKindDefinition.SettingKey("staleAfterDays") -> config.staleAfterDays.isDefined,
        ManagerKindDefinition.SettingKey("inferFilter") -> config.inferFilter.isDefined,
        ManagerKindDefinition.SettingKey("minSources") -> config.minSources.isDefined,
        ManagerKindDefinition.SettingKey("maxArticles") -> config.maxArticles.isDefined,
        ManagerKindDefinition.SettingKey("sweeps") -> config.sweeps.isDefined,
        ManagerKindDefinition.SettingKey("autoIngest") -> config.autoIngest.isDefined,
        ManagerKindDefinition.SettingKey("autoIngestPerDay") -> config.autoIngestPerDay.isDefined,
        ManagerKindDefinition.SettingKey("dailyUsd") -> config.dailyUsd.isDefined,
        ManagerKindDefinition.SettingKey("autoApprove") -> config.autoApprove.isDefined,
        ManagerKindDefinition.SettingKey("extendMinNew") -> config.extendMinNew.isDefined
      ).collect { case (key, true) => key }

    def merged(base: Config, over: Config): Config = Config(
      maxRuns = over.maxRuns.orElse(base.maxRuns),
      maxOpen = over.maxOpen.orElse(base.maxOpen),
      rounds = over.rounds.orElse(base.rounds),
      maxRunsPerArticle = over.maxRunsPerArticle.orElse(base.maxRunsPerArticle),
      noProgressRuns = over.noProgressRuns.orElse(base.noProgressRuns),
      reopenLimit = over.reopenLimit.orElse(base.reopenLimit),
      cooldownMinutes = over.cooldownMinutes.orElse(base.cooldownMinutes),
      lowWater = over.lowWater.orElse(base.lowWater),
      refillBatch = over.refillBatch.orElse(base.refillBatch),
      maxFailures = over.maxFailures.orElse(base.maxFailures),
      budgetUsd = over.budgetUsd.orElse(base.budgetUsd),
      includeTags = over.includeTags.orElse(base.includeTags),
      includeGoal = over.includeGoal.orElse(base.includeGoal),
      models = over.models.orElse(base.models),
      staleAfterDays = over.staleAfterDays.orElse(base.staleAfterDays),
      inferFilter = over.inferFilter.orElse(base.inferFilter),
      minSources = over.minSources.orElse(base.minSources),
      maxArticles = over.maxArticles.orElse(base.maxArticles),
      sweeps = over.sweeps.orElse(base.sweeps),
      autoIngest = over.autoIngest.orElse(base.autoIngest),
      autoIngestPerDay = over.autoIngestPerDay.orElse(base.autoIngestPerDay),
      dailyUsd = over.dailyUsd.orElse(base.dailyUsd),
      autoApprove = over.autoApprove.orElse(base.autoApprove),
      extendMinNew = over.extendMinNew.orElse(base.extendMinNew)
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
    enum Waiting derives CanEqual:
      case ForPerson, ForNobody

    def waiting(manager: Manager, item: Item, run: Option[RunState]): Waiting =
      if manager.state != Manager.State.Stopped && (
          (item.status == Status.Held && item.hold.forall(_.focus.isEmpty)) ||
            (item.status == Status.Active && run.contains(RunState.Waiting))
        )
      then Waiting.ForPerson
      else Waiting.ForNobody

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
      def hinted: Priority = Priority(5)
      def person: Priority = Priority(10)
      def mostHinted: Priority = Priority(20)
      private[automation] def within(priority: Priority, most: Priority): Boolean =
        unwrap(priority).abs <= unwrap(most)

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
        def at(time: Time): Until = carry(Time.written(time))
        private[automation] def passed(until: Until, now: Time): Boolean =
          instant(until).exists(at => Time.due(time = Time.stamped(at), now = now))

        private[automation] def readable(until: Until): Boolean = instant(until).isDefined

        private def instant(until: Until): Option[Instant] =
          val written = unwrap(until).trim
          try Some(Instant.parse(written))
          catch
            case _: DateTimeParseException =>
              try Some(LocalDate.parse(written).atStartOfDay(ZoneOffset.UTC).toInstant)
              catch case _: DateTimeParseException => None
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

    enum Listed derives CanEqual:
      case Live, Every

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
      object Action extends Newtype[String, Pure]:
        private[automation] def none(action: Action): Boolean =
          val word = folded(action)
          word.isEmpty || word == "none"
        private[Effect] def folded(action: Action): String = unwrap(action).trim.toLowerCase(Locale.ROOT)
      type Target = Target.T
      object Target extends Newtype[String, Pure]:
        def trimmed(target: Target): Option[Target] = Option(unwrap(target).trim).filter(_.nonEmpty).map(carry)
      type Tag = Tag.T
      object Tag extends Newtype[String, Pure]:
        private[automation] def same(one: Tag, other: Tag): Boolean =
          unwrap(one).trim.equalsIgnoreCase(unwrap(other).trim)
      type Topic = Topic.T
      object Topic extends Newtype[String, Pure]:
        private[automation] def same(one: Topic, other: Topic): Boolean =
          unwrap(one).trim.equalsIgnoreCase(unwrap(other).trim)

      enum Verb(val action: Action) derives CanEqual:
        case Prioritise extends Verb(Action("prioritise"))
        case Hold extends Verb(Action("hold"))
        case Skip extends Verb(Action("skip"))
        case Config extends Verb(Action("config"))

      object Verb:
        def read(action: Action): Option[Verb] =
          values.find(verb => Action.folded(verb.action) == Action.folded(action))
        def person: Vector[Verb] = Vector(Prioritise, Hold, Skip)
        def proposable: Vector[Verb] = Vector(Prioritise, Hold, Skip, Config)

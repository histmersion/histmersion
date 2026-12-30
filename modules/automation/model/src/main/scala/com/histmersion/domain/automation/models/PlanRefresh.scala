package com.histmersion
package domain.automation.models

import domain.kernel.problem.{Outcome as KernelOutcome, Problem as KernelProblem, Problems}
import kernel.Newtype
import util.nonempty.NonEmptyVector
import util.runtime.{Live, SingleFlight}

import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, Instant}

import scala.caps.SharedCapability

final class PlanRefresh(
    pools: PlanPoolService,
    reader: PlanRefresh.Reader,
    live: Live[PlanRefresh.Settings],
    clock: Clock
) extends SharedCapability:
  import PlanRefresh.*

  private def settings: Settings = live.current

  private val flights = SingleFlight[PlanPool, Either[Problems, Outcome]]()

  def standing(
      pool: PlanPool,
      model: Option[ModelRef.Model],
      trigger: PlanPoolService.Trigger
  ): Either[Problems, View] =
    for
      before <- view(pool, model)
      after <- decided(pool, before.need, trigger, Force.Safe) match
        case Decision.Refresh(_) =>
          val _ = flights.run(pool)(rechecked(pool, model, trigger, Force.Safe)).answer
          view(pool, model)
        case Decision.Skip(Skip.Throttled)                         => view(pool, model)
        case Decision.Skip(Skip.Off | Skip.NoLogin | Skip.Decides) => Right(before)
    yield after

  def refresh(pool: PlanPool, trigger: PlanPoolService.Trigger, force: Force): Either[Problems, Outcome] =
    view(pool, None).flatMap(before =>
      decided(pool, before.need, trigger, force) match
        case Decision.Refresh(_) => flights.run(pool)(rechecked(pool, None, trigger, force)).answer
        case Decision.Skip(why)  => Right(Outcome.Skipped(why))
    )

  private def rechecked(
      pool: PlanPool,
      model: Option[ModelRef.Model],
      trigger: PlanPoolService.Trigger,
      force: Force
  ): Either[Problems, Outcome] =
    view(pool, model).flatMap(now =>
      decided(pool, now.need, trigger, force) match
        case Decision.Refresh(_) => taken(pool, trigger)
        case Decision.Skip(why)  => Right(Outcome.Skipped(why))
    )

  def limitEnds(problem: ModelClients.Problem, now: Spend.At): Option[Spend.At] = problem match
    case ModelClients.Problem.LimitedUntil(_, resetsAt) =>
      Some(Spend.At.of(Instant.ofEpochSecond(ModelClients.Seconds.count(resetsAt))))
    case ModelClients.Problem.Limited(_, Some(after)) =>
      Some(Spend.At.later(now, ModelClients.Seconds.count(after)))
    case ModelClients.Problem.Limited(_, None) => Some(cooledAfter(now))
    case ModelClients.Problem.Unknown(_, _) | ModelClients.Problem.SwitchedOff(_, _) |
        ModelClients.Problem.PlanOutsideLoopback(_) | ModelClients.Problem.Failed(_, _) |
        ModelClients.Problem.Unready(_, _) | ModelClients.Problem.Unlisted(_, _) =>
      None

  def cooledAfter(now: Spend.At): Spend.At = Spend.At.later(now, Seconds.count(settings.cooldown))

  def lastObserved(pool: PlanPool): Either[Problems, Option[Spend.At]] =
    pools.readings(pool).map(_.map(_.observedAt).maxOption)

  def limited(pool: PlanPool, problem: ModelClients.Problem): Either[Problems, Unit] =
    limitEnds(problem, Spend.At.now(clock)) match
      case None      => Right(())
      case Some(end) =>
        pools
          .state(pool)
          .flatMap(state =>
            pools.refuse(
              pool,
              Some(PlanStanding.Refusal(PlanStanding.Reason("the plan's usage limit"), Some(end))),
              state.planType
            )
          )

  def stepped(pool: PlanPool): Either[Problems, Outcome] = pool match
    case PlanPool.ChatgptPlan => refresh(pool, PlanPoolService.Trigger.Paused, Force.Polled)
    case PlanPool.ClaudePlan  => Right(Outcome.Skipped(Skip.Decides))

  def view(pool: PlanPool, model: Option[ModelRef.Model]): Either[Problems, View] =
    val now = Spend.At.now(clock)
    for
      readings <- pools.readings(pool)
      state <- pools.state(pool)
      rules = settings.rules(pool, state)
    yield View(
      standing = PlanStanding.of(readings, state, rules, now, model),
      need = PlanStanding.need(readings, state, rules, now, model),
      login = reader.login(pool)
    )

  private def decided(
      pool: PlanPool,
      need: Option[PlanStanding.Need],
      trigger: PlanPoolService.Trigger,
      force: Force
  ): Decision =
    if settings.mode(pool) == Mode.Off then Decision.Skip(Skip.Off)
    else
      reader.login(pool) match
        case Login.Missing(_)                 => Decision.Skip(Skip.NoLogin)
        case Login.Present | Login.Unknown(_) =>
          force match
            case Force.Forced => Decision.Refresh(trigger)
            case Force.Polled =>
              if throttled(pool, settings.poll) then Decision.Skip(Skip.Throttled) else Decision.Refresh(trigger)
            case Force.Safe =>
              need match
                case None                                     => Decision.Skip(Skip.Decides)
                case Some(_) if throttled(pool, settings.gap) => Decision.Skip(Skip.Throttled)
                case Some(_)                                  => Decision.Refresh(trigger)

  private def throttled(pool: PlanPool, gap: Seconds): Boolean =
    val since = Spend.At.later(Spend.At.now(clock), -Seconds.count(gap))
    pools.attempts(pool, since).toOption.exists(attempts => attempts.last.isDefined)

  private def taken(pool: PlanPool, trigger: PlanPoolService.Trigger): Either[Problems, Outcome] =
    val read = reader.read(pool)
    val at = Spend.At.now(clock)
    val mode = pool match
      case PlanPool.ClaudePlan  => PlanPoolService.Mode.Probe
      case PlanPool.ChatgptPlan => PlanPoolService.Mode.AppServer
    read match
      case Left(problems) =>
        pools
          .attempted(pool, PlanPoolService.Attempt(at, mode, trigger, PlanPoolService.Result.Failed, failed(problems)))
          .map(_ => Outcome.Failed(problems))
      case Right(taken) =>
        for
          _ <- pools.record(pool, taken.readings)
          state <- pools.state(pool)
          _ <- pools.refuse(pool, taken.refusal, taken.planType.orElse(state.planType))
          _ <- pools.attempted(
            pool,
            PlanPoolService.Attempt(at, mode, trigger, PlanPoolService.Result.Read, summary(taken.readings))
          )
        yield Outcome.Read(taken.readings)

  private def failed(problems: Problems): PlanPoolService.Detail =
    PlanPoolService.Detail.lift.carried(Misread.Text.of(s"${problems.length} problem(s) reading the pool"))

  private def summary(readings: Vector[PlanReading]): PlanPoolService.Detail =
    PlanPoolService.Detail.lift.carried(
      Misread.Text.of(
        PlanReading
          .newest(readings)
          .map(reading =>
            s"${PlanReading.Kind.text(reading.window.kind)} ${PlanReading.Percent.value(reading.used).bigDecimal.toPlainString}% used"
          )
          .mkString(", ")
      )
    )

object PlanRefresh:
  type Seconds = Seconds.T
  object Seconds extends Newtype[Long, Pure]:
    private[models] def count(seconds: Seconds): Long = unwrap(seconds)

  enum Mode derives CanEqual:
    case Auto, Probe, Off

  enum Force derives CanEqual:
    case Safe, Forced, Polled

  enum Login derives CanEqual:
    case Present
    case Missing(why: PlanStanding.Reason)
    case Unknown(why: PlanStanding.Reason)

  enum Skip derives CanEqual:
    case Off, NoLogin, Decides, Throttled

  enum Decision derives CanEqual:
    case Refresh(trigger: PlanPoolService.Trigger)
    case Skip(why: PlanRefresh.Skip)

  enum Outcome derives CanEqual:
    case Read(readings: Vector[PlanReading])
    case Failed(problems: Problems)
    case Skipped(why: Skip)

  final case class View(standing: PlanStanding, need: Option[PlanStanding.Need], login: Login) derives CanEqual

  final case class Taken(
      readings: Vector[PlanReading],
      refusal: Option[PlanStanding.Refusal],
      planType: Option[PlanStanding.PlanType]
  ) derives CanEqual

  trait Reader extends SharedCapability:
    def login(pool: PlanPool): Login
    def read(pool: PlanPool): Either[Problems, Taken]

  object Reader:
    def none: Reader = new Reader:
      def login(pool: PlanPool): Login = Login.Unknown(PlanStanding.Reason("no runtime reads this plan's windows"))
      def read(pool: PlanPool): Either[Problems, Taken] = Left(NonEmptyVector.one(Problem.NoReader(pool)))

  enum Problem extends KernelProblem derives CanEqual:
    case NoReader(pool: PlanPool)

    def outcome: KernelOutcome = KernelOutcome.Unavailable

  final case class PoolSettings(floors: PlanFloors, mode: Mode) derives CanEqual

  final case class Probe(
      model: ModelRef.Model,
      maxTokens: ToolLoop.MaxTokens,
      probeTimeout: Seconds,
      readTimeout: Seconds
  ) derives CanEqual

  final case class Settings(
      claude: PoolSettings,
      chatgpt: PoolSettings,
      default: PlanFloors.Floor,
      margin: PlanFloors.Floor,
      gap: Seconds,
      poll: Seconds,
      cooldown: Seconds
  ) derives CanEqual:
    def mode(pool: PlanPool): Mode = of(pool).mode

    def rules(pool: PlanPool, state: PlanStanding.State): PlanStanding.Rules =
      PlanStanding.Rules(
        floors = state.floors.flatMap(spec => PlanFloors.Spec.floors(spec).toOption).getOrElse(of(pool).floors),
        default = default,
        stale = PlanStanding.Seconds.lift.carried(gap),
        margin = margin
      )

    private def of(pool: PlanPool): PoolSettings = pool match
      case PlanPool.ClaudePlan  => claude
      case PlanPool.ChatgptPlan => chatgpt

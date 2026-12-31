package com.histmersion
package domain.automation.models

import api.automation.models.{ModelsInfo, QuotaInfo}
import api.kernel.contribution.PluginStanding
import domain.automation.agents.AgentRole
import domain.automation.scheduler.Pass
import domain.automation.workflows.WorkflowDefinition
import domain.kernel.contribution.PluginContribution
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import kernel.Newtype
import util.nonempty.NonEmptyVector
import util.runtime.Live

import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

import java.time.Clock

import scala.caps.SharedCapability

final class ModelControllers(
    settings: ModelSettingsService,
    defaults: Live[ModelSettings.Defaults],
    picker: ModelPicker,
    pools: PlanPoolService,
    refresh: PlanRefresh,
    rules: Live[PlanRefresh.Settings],
    clock: Clock,
    contributions: PluginContribution.Directory,
    engine: ModelControllers.Engine
) extends SharedCapability:
  import ModelControllers.*

  def models: Either[Problems, ModelsInfo] =
    for
      saved <- settings.saved
      roles <- AgentRole.values.toVector.foldLeft[Either[Problems, Vector[ModelsInfo.RoleChain]]](Right(Vector.empty))(
        (before, role) => before.flatMap(done => chained(saved, role).map(done :+ _))
      )
      used <- usage
    yield ModelsInfo(
      roles,
      saved.allowancesIn(defaults.current).map(inEffect => allowance(inEffect, used)),
      engine.pipelines.sorted.map(ModelsInfo.Pipeline.lift.rewrapped(_)),
      engine.maxRuns.map(ModelsInfo.Runs.lift.rewrapped(_))
    )

  def setChain(role: ModelsInfo.Role, asked: ModelsInfo.ChainSet): Either[Problems, ModelsInfo.RoleChain] =
    for
      named <- roleOf(role)
      chain <- chainOf(asked.models)
      _ <- settings.chainSet(named, chain)
      saved <- settings.saved
      shown <- chained(saved, named)
    yield shown

  def resetChain(role: ModelsInfo.Role): Either[Problems, ModelsInfo.RoleChain] =
    for
      named <- roleOf(role)
      _ <- settings.chainReset(named)
      saved <- settings.saved
      shown <- chained(saved, named)
    yield shown

  def setAllowance(asked: ModelsInfo.AllowanceSet): Either[Problems, ModelsInfo.AllowanceStatus] =
    val target = Allowance.Target.Wire.parsed(Allowance.Target.Wire.lift.carried(asked.target))
    val limits = asked.limits.map(limit => Limit.Spec.limit(Limit.Spec.lift.carried(limit)))
    val misread = target.left.toOption.toVector ++ limits.collect { case Left(problem) => problem }
    NonEmptyVector.from(misread) match
      case Some(problems) => Left(problems)
      case None           =>
        for
          at <- target.left.map(NonEmptyVector.one(_))
          read <- Allowance
            .of(
              at,
              limits.collect { case Right(limit) => limit },
              asked.reservePct.fold(Allowance.Reserve.none)(Allowance.Reserve.lift.carried(_))
            )
            .left
            .map(NonEmptyVector.one(_))
          saved <- settings.allowanceSet(read)
          used <- usage
        yield allowance(
          ModelSettings.InEffect(ModelSettings.Saved(saved.target.wire, Right(saved)), ModelSettings.Source.Saved),
          used
        )

  def removeAllowance(target: ModelsInfo.Target): Either[Problems, ModelsInfo.Removed] =
    for
      parsed <- Allowance.Target.Wire
        .parsed(Allowance.Target.Wire.lift.carried(target))
        .left
        .map(NonEmptyVector.one(_))
      reset <- settings.allowanceReset(parsed)
    yield ModelsInfo.Removed(
      target,
      reset match
        case ModelSettings.Reset.Removed   => ModelsInfo.Reset.Removed
        case ModelSettings.Reset.Unchanged => ModelsInfo.Reset.Unchanged
    )

  def quota: Either[Problems, QuotaInfo] =
    for
      saved <- settings.saved
      plans <- PlanPool.values.toVector.foldLeft[Either[Problems, Vector[QuotaInfo.PoolStatus]]](Right(Vector.empty))(
        (before, pool) => before.flatMap(done => status(pool).map(done :+ _))
      )
      cooling <- picker.cooling
      used = usage.fold(_ => Map.empty, identity)
    yield QuotaInfo(
      plans,
      AgentRole.values.toVector.map { role =>
        val inEffect = saved.fallthroughOf(role, defaults.current)
        QuotaInfo.RoleFallthrough(name(role), fallthrough(inEffect.value), source(inEffect.source))
      },
      saved.allowancesIn(defaults.current).map(inEffect => allowance(inEffect, used)),
      cooling.map(cooldown =>
        cooldown
          .into[QuotaInfo.Cooldown]
          .withFieldComputed(_.model, cooled => model(cooled.model))
          .withFieldConst(_.reason, ModelWording.cooling)
          .transform
      )
    )

  def setPool(pool: QuotaInfo.Pool, asked: QuotaInfo.PoolSet): Either[Problems, QuotaInfo.PoolStatus] =
    for
      plan <- poolOf(pool)
      _ <- asked.hold.fold[Either[Problems, Unit]](Right(()))(hold =>
        pools
          .hold(plan, if hold == QuotaInfo.Held.Held then PlanStanding.Held.Held else PlanStanding.Held.Free)
          .map(_ => ())
      )
      _ <- asked.floors.fold[Either[Problems, Unit]](Right(()))(floors =>
        PlanFloors.Spec
          .floors(PlanFloors.Spec.lift.carried(floors))
          .flatMap(read =>
            if read.byWindow.isEmpty then pools.floorsReset(plan).map(_ => ())
            else pools.floorsSet(plan, read).map(_ => ())
          )
      )
      shown <- status(plan)
    yield shown

  def setFallthrough(role: ModelsInfo.Role, asked: QuotaInfo.FallthroughSet): Either[Problems, QuotaInfo] =
    for
      named <- roleOf(role)
      _ <- settings.fallthroughSet(
        named,
        asked.fallthrough match
          case ModelsInfo.Fallthrough.Allowed => Chain.Fallthrough.Allowed
          case ModelsInfo.Fallthrough.Refused => Chain.Fallthrough.Refused
      )
      shown <- quota
    yield shown

  def refreshed(asked: QuotaInfo.Refresh): Either[Problems, Vector[QuotaInfo.Refreshed]] =
    for
      chosen <- asked.pool.fold[Either[Problems, Vector[PlanPool]]](Right(PlanPool.values.toVector))(pool =>
        poolOf(pool).map(Vector(_))
      )
      outcomes <- chosen.foldLeft[Either[Problems, Vector[QuotaInfo.Refreshed]]](Right(Vector.empty))((before, pool) =>
        before.flatMap(done =>
          refresh
            .refresh(pool, PlanPoolService.Trigger.Command, PlanRefresh.Force.Forced)
            .map(outcome => done :+ QuotaInfo.Refreshed(poolName(pool), ModelWording.refreshed(outcome)))
        )
      )
    yield outcomes

  private def chained(saved: ModelSettings, role: AgentRole): Either[Problems, ModelsInfo.RoleChain] =
    val chain = saved.chain(role, defaults.current)
    val through = saved.fallthroughOf(role, defaults.current)
    chain.value match
      case Left(problems) =>
        Right(
          ModelsInfo.RoleChain(
            role = name(role),
            source = source(chain.source),
            models = Vector.empty,
            active = None,
            fallthrough = fallthrough(through.value),
            fallthroughSource = source(through.source),
            problems = whys(problems)
          )
        )
      case Right(models) =>
        picker
          .view(models, through.value)
          .map { picked =>
            val active = picked.choice match
              case Chain.Choice.Picked(chosen, _)                                => Some(model(chosen))
              case Chain.Choice.Unusable(_) | Chain.Choice.Exhausted(_, _, _, _) => None
            ModelsInfo.RoleChain(
              role = name(role),
              source = source(chain.source),
              models = picked.standings.map((ref, standing) => entry(ref, standing, plugin(ref))),
              active = active,
              fallthrough = fallthrough(through.value),
              fallthroughSource = source(through.source),
              problems = Vector.empty
            )
          }

  private def status(pool: PlanPool): Either[Problems, QuotaInfo.PoolStatus] =
    for
      view <- refresh.view(pool, None)
      state <- pools.state(pool)
      attempts <- pools.attempts(pool, Window.Day.earliest(Spend.At.now(clock)))
    yield
      val inEffect = rules.current.rules(pool, state)
      val (reasons, until) = view.standing.verdict match
        case PlanStanding.Verdict.Usable(note)        => (note.toVector.map(ModelWording.note), None)
        case PlanStanding.Verdict.Blocked(why, ended) => (why.map(ModelWording.blocked), ended.map(at))
      QuotaInfo.PoolStatus(
        pool = poolName(pool),
        title = QuotaInfo.Title.lift.carried(pool.title),
        floors = QuotaInfo.Floors.lift.carried(inEffect.floors.spec),
        floorsSource = if state.floors.isDefined then ModelsInfo.Source.Saved else ModelsInfo.Source.Config,
        held = if state.held == PlanStanding.Held.Held then QuotaInfo.Held.Held else QuotaInfo.Held.Free,
        usable = usable(view.standing.use),
        reasons = reasons,
        until = until,
        login = login(view.login),
        windows = view.standing.windows.map(window),
        refreshesToday = QuotaInfo.Count.lift.carried(attempts.count),
        lastRefresh = attempts.last.map(ModelWording.attempt)
      )

  private def window(state: PlanStanding.WindowState): QuotaInfo.WindowStatus =
    QuotaInfo.WindowStatus(
      limit = QuotaInfo.Kind.lift.carried(state.reading.window.limit),
      kind = QuotaInfo.Kind.lift.carried(state.reading.window.kind),
      usedPct = QuotaInfo.Percent.lift.carried(state.reading.used),
      leftPct = QuotaInfo.Percent.lift.carried(PlanReading.Percent.of(state.reading.left)),
      floor = QuotaInfo.Count.lift.carried(state.floor),
      usable = if state.blocking.isEmpty then QuotaInfo.Usable.Usable else QuotaInfo.Usable.Blocked,
      staleness = state.staleness match
        case PlanStanding.Staleness.Fresh => QuotaInfo.Staleness.Fresh
        case PlanStanding.Staleness.Stale => QuotaInfo.Staleness.Stale,
      resetsAt = state.reading.resetsAt.map(at),
      observedAt = at(state.reading.observedAt),
      source = ModelWording.source(state.reading.source),
      why = state.blocking.map(blocking => ModelWording.blocked(PlanStanding.Why.Window(blocking)))
    )

  private def usage: Either[Problems, Map[Allowance.Target.Wire, Vector[Limit.State]]] =
    picker.allowances.map(_.map(use => use.target.wire -> use.limits).toMap)

  private def allowance(
      inEffect: ModelSettings.InEffect[ModelSettings.Saved],
      used: Map[Allowance.Target.Wire, Vector[Limit.State]]
  ): ModelsInfo.AllowanceStatus =
    inEffect.value.read match
      case Right(read) =>
        val states = used.getOrElse(inEffect.value.target, Vector.empty)
        val verdict = Option.when(states.nonEmpty)(Limit.verdict(states))
        ModelsInfo.AllowanceStatus(
          ModelsInfo.Target.lift.carried(inEffect.value.target),
          source(inEffect.source),
          read.limits.map(ModelWording.limit),
          ModelsInfo.Reserve.lift.carried(read.reserve),
          ModelsInfo.Readable.Readable,
          states.map(limitUse),
          verdict.map(found => usability(found.usable)),
          verdict.flatMap(_.freesAt).map(at)
        )
      case Left(_) =>
        ModelsInfo.AllowanceStatus(
          ModelsInfo.Target.lift.carried(inEffect.value.target),
          source(inEffect.source),
          Vector.empty,
          ModelsInfo.Reserve(0),
          ModelsInfo.Readable.Unreadable,
          Vector.empty,
          None,
          None
        )

  private def plugin(ref: ModelRef): PluginStanding =
    contributions.standing(
      PluginContribution(PluginContribution.Kind.Ai, PluginContribution.Id.lift.carried(ref.provider))
    ) match
      case PluginContribution.Standing.Installed(found) =>
        PluginStanding.Installed(PluginStanding.Plugin.lift.carried(found))
      case PluginContribution.Standing.Known(found) => PluginStanding.Known(PluginStanding.Plugin.lift.carried(found))
      case PluginContribution.Standing.NotInstalled => PluginStanding.NotInstalled

object ModelControllers:
  final case class Engine(pipelines: Vector[WorkflowDefinition.Id], maxRuns: Option[Pass.Places]) derives CanEqual

  object Engine:
    def none: Engine = Engine(Vector.empty, None)

  enum Problem extends KernelProblem derives CanEqual:
    case UnknownRole(role: ModelsInfo.Role)
    case UnknownPool(pool: QuotaInfo.Pool)

    def outcome: Outcome = Outcome.Usage

  private def roleOf(role: ModelsInfo.Role): Either[Problems, AgentRole] =
    AgentRole.named(AgentRole.Name.lift.carried(role)).toRight(NonEmptyVector.one(Problem.UnknownRole(role)))

  private def poolOf(pool: QuotaInfo.Pool): Either[Problems, PlanPool] =
    PlanPool.named(Billing.Pool.lift.carried(pool)).toRight(NonEmptyVector.one(Problem.UnknownPool(pool)))

  private def chainOf(models: Vector[ModelsInfo.Model]): Either[Problems, Chain] =
    val read = models.map(model => ModelRef.Wire.parsed(ModelRef.Wire.lift.carried(model)))
    NonEmptyVector.from(read.collect { case Left(misread) => misread }) match
      case Some(problems) => Left(problems)
      case None           => Chain.of(read.collect { case Right(ref) => ref })

  private def entry(ref: ModelRef, standing: Chain.Standing, plugin: PluginStanding): ModelsInfo.ChainEntry =
    standing match
      case Chain.Standing.Usable =>
        ModelsInfo.ChainEntry(model(ref), ModelsInfo.Standing.Usable, Vector.empty, None, plugin)
      case Chain.Standing.Unready(problems) =>
        ModelsInfo.ChainEntry(model(ref), ModelsInfo.Standing.Unready, whys(problems), None, plugin)
      case Chain.Standing.Unavailable(problems) =>
        ModelsInfo.ChainEntry(model(ref), ModelsInfo.Standing.Unavailable, whys(problems), None, plugin)
      case Chain.Standing.Exhausted(problems, frees, _, _) =>
        ModelsInfo.ChainEntry(model(ref), ModelsInfo.Standing.Exhausted, whys(problems), frees.map(at), plugin)

  private def limitUse(state: Limit.State): ModelsInfo.LimitUse =
    ModelsInfo.LimitUse(
      limit = ModelWording.limit(state.limit),
      used = figure(state.used),
      remaining = figure(state.remaining),
      reserve = figure(state.reserve),
      usable = usability(state.usable),
      freesAt = state.freesAt.map(at)
    )

  private def usability(usable: Limit.Usable): ModelsInfo.Usability = usable match
    case Limit.Usable.Usable   => ModelsInfo.Usability.Usable
    case Limit.Usable.Unusable => ModelsInfo.Usability.Unusable

  private def figure(amount: BigDecimal): ModelsInfo.Amount = ModelsInfo.Amount.lift.carried(Figure.of(amount))

  private type Figure = Figure.T
  private object Figure extends Newtype[BigDecimal, Pure]:
    private[ModelControllers] def of(amount: BigDecimal): Figure = carry(amount)

  private def usable(use: PlanStanding.Use): QuotaInfo.Usable = use match
    case PlanStanding.Use.Usable  => QuotaInfo.Usable.Usable
    case PlanStanding.Use.Blocked => QuotaInfo.Usable.Blocked

  private def login(login: PlanRefresh.Login): QuotaInfo.Login = login match
    case PlanRefresh.Login.Present    => QuotaInfo.Login.Present
    case PlanRefresh.Login.Missing(_) => QuotaInfo.Login.Missing
    case PlanRefresh.Login.Unknown(_) => QuotaInfo.Login.Unknown

  private def name(role: AgentRole): ModelsInfo.Role = ModelsInfo.Role.lift.carried(role.name)

  private def model(ref: ModelRef): ModelsInfo.Model = ModelsInfo.Model.lift.carried(ref.wire)

  private def poolName(pool: PlanPool): QuotaInfo.Pool = QuotaInfo.Pool.lift.carried(pool.pool)

  private def at(at: Spend.At): ModelsInfo.At = ModelsInfo.At.lift.carried(at)

  private def whys(problems: Problems): Vector[ModelsInfo.Why] = problems.toVector.map(ModelWording.line)

  private def source(source: ModelSettings.Source): ModelsInfo.Source = source match
    case ModelSettings.Source.Config => ModelsInfo.Source.Config
    case ModelSettings.Source.Saved  => ModelsInfo.Source.Saved

  private def fallthrough(fallthrough: Chain.Fallthrough): ModelsInfo.Fallthrough = fallthrough match
    case Chain.Fallthrough.Allowed => ModelsInfo.Fallthrough.Allowed
    case Chain.Fallthrough.Refused => ModelsInfo.Fallthrough.Refused

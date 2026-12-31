package com.histmersion
package domain.automation.models

import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import util.nonempty.NonEmptyVector

import java.time.Clock

import scala.annotation.tailrec
import scala.caps.SharedCapability

final class ModelPicker(
    clients: ModelClients,
    settings: ReservingClients.Settings,
    admissions: Admissions,
    plans: PlanRefresh,
    cooldowns: ModelCooldownService,
    clock: Clock
) extends SharedCapability:
  def pick(chain: Chain, fallthrough: Chain.Fallthrough): Either[Problems, ModelPicker.Picked] =
    pick(chain, fallthrough, Map.empty)

  def pick(
      chain: Chain,
      fallthrough: Chain.Fallthrough,
      blocked: Map[ModelRef, Chain.Standing.Exhausted]
  ): Either[Problems, ModelPicker.Picked] = looked(chain, fallthrough, ModelPicker.Look.Pick, blocked)

  def view(chain: Chain, fallthrough: Chain.Fallthrough): Either[Problems, ModelPicker.Picked] =
    looked(chain, fallthrough, ModelPicker.Look.View, Map.empty)

  def billing(ref: ModelRef): Either[Problems, Billing] = settings.spending.flatMap(_.billing(ref))

  def allowances: Either[Problems, Vector[ModelPicker.AllowanceUse]] =
    settings.spending.map { spending =>
      admissions.configure(spending.caps)
      val now = Spend.At.now(clock)
      val standings = admissions.standing(now).map(standing => standing.cap.key -> standing).toMap
      spending.allowances.map(allowance =>
        ModelPicker.AllowanceUse(
          allowance.target,
          allowance.limits.map { limit =>
            val key = Spending.limitKey(allowance.target, limit)
            Limit.admitted(limit, allowance.reserve, standings.get(key), admissions.frees(key, now))
          }
        )
      )
    }

  def cooling: Either[Problems, Vector[ModelCooldown]] =
    cooldowns
      .cooling(Spend.At.now(clock))
      .map(active =>
        settings.spending.fold(
          _ => active,
          spending =>
            active.filter(cooldown =>
              standing(spending, cooldown.model, ModelPicker.Look.View, Map(cooldown.model -> cooldown)) match
                case Chain.Standing.Usable => false
                case Chain.Standing.Unready(_) | Chain.Standing.Unavailable(_) | Chain.Standing.Exhausted(_, _, _, _) =>
                  true
            )
        )
      )

  def limited(ref: ModelRef, problems: Problems): Either[Problems, Option[Chain.Standing.Exhausted]] =
    problems.toVector match
      case Vector(problem @ ModelClients.Problem.Limited(model, _)) if model == ref =>
        settings.spending.flatMap(spending => reported(spending, ref, problem, problems))
      case Vector(problem @ ModelClients.Problem.LimitedUntil(model, _)) if model == ref =>
        settings.spending.flatMap(spending => reported(spending, ref, problem, problems))
      case Vector(Admissions.Problem.Refused(cap, _, bound, _)) =>
        settings.spending.map { spending =>
          val owned = spending.allowances
            .filter(_.target.covers(ref))
            .exists(allowance => allowance.limits.exists(limit => Spending.limitKey(allowance.target, limit) == cap))
          Option.when(owned)(
            Chain.Standing.Exhausted(
              problems,
              admissions.frees(cap, bound, Spend.At.now(clock)),
              None,
              Chain.PlanBlocked.Clear
            )
          )
        }
      case _ => Right(None)

  private def reported(
      spending: Spending,
      ref: ModelRef,
      problem: ModelClients.Problem,
      problems: Problems
  ): Either[Problems, Option[Chain.Standing.Exhausted]] =
    for
      billing <- spending.billing(ref)
      cooled <- cool(ref, problem)
      exhausted <- billing match
        case Billing.Metered(_) =>
          Right(
            cooled.map[Chain.Standing.Exhausted](cooldown =>
              Chain.Standing.Exhausted(problems, Some(cooldown.until), None, Chain.PlanBlocked.Clear)
            )
          )
        case Billing.Plan(pool) => planLimited(ref, pool, problem, problems)
    yield exhausted

  private def cool(ref: ModelRef, problem: ModelClients.Problem): Either[Problems, Option[ModelCooldown]] =
    val now = Spend.At.now(clock)
    plans.limitEnds(problem, now) match
      case None        => Right(None)
      case Some(until) =>
        val cooldown =
          ModelCooldown.reported(model = ref, until = until, now = now, fallback = plans.cooledAfter(now))
        cooldowns.cool(cooldown).map(_ => Some(cooldown))

  private def planLimited(
      ref: ModelRef,
      pool: Billing.Pool,
      problem: ModelClients.Problem,
      problems: Problems
  ): Either[Problems, Option[Chain.Standing.Exhausted]] =
    PlanPool.named(pool) match
      case None       => Right(None)
      case Some(plan) =>
        for
          _ <- plans.limited(plan, problem)
          view <- plans.view(plan, Some(ref.model))
        yield Some(view.standing.verdict match
          case PlanStanding.Verdict.Blocked(why, until) =>
            Chain.Standing.Exhausted(
              problems,
              until,
              Option.when(why.contains(PlanStanding.Why.Held))(pool),
              Chain.PlanBlocked.Blocked
            )
          case PlanStanding.Verdict.Usable(_) =>
            Chain.Standing.Exhausted(problems, None, None, Chain.PlanBlocked.Blocked))

  private def looked(
      chain: Chain,
      fallthrough: Chain.Fallthrough,
      look: ModelPicker.Look,
      blocked: Map[ModelRef, Chain.Standing.Exhausted]
  ): Either[Problems, ModelPicker.Picked] =
    for
      spending <- settings.spending
      active <- cooldowns.cooling(Spend.At.now(clock))
    yield
      admissions.configure(spending.caps)
      val cooling = active.map(cooldown => cooldown.model -> cooldown).toMap
      val paid = chain.models
        .map(ref => ref -> spending.billing(ref).fold(_ => Chain.Paid.Paid, _.paid))
        .toMap
      val known = look match
        case ModelPicker.Look.Pick => blocked
        case ModelPicker.Look.View => chain.models.map(ref => ref -> standing(spending, ref, look, cooling)).toMap
      picking(chain, fallthrough, spending, paid, known, cooling)

  @tailrec private def picking(
      chain: Chain,
      fallthrough: Chain.Fallthrough,
      spending: Spending,
      paid: Map[ModelRef, Chain.Paid],
      known: Map[ModelRef, Chain.Standing],
      cooling: Map[ModelRef, ModelCooldown]
  ): ModelPicker.Picked =
    chain.inspect(known, ref => paid.getOrElse(ref, Chain.Paid.Paid), fallthrough) match
      case Chain.Inspection.Need(ref) =>
        picking(
          chain,
          fallthrough,
          spending,
          paid,
          known.updated(ref, standing(spending, ref, ModelPicker.Look.Pick, cooling)),
          cooling
        )
      case Chain.Inspection.Chosen(choice) =>
        ModelPicker.Picked(choice, chain.models.flatMap(ref => known.get(ref).map(ref -> _)))

  private def standing(
      spending: Spending,
      ref: ModelRef,
      look: ModelPicker.Look,
      cooling: Map[ModelRef, ModelCooldown]
  ): Chain.Standing =
    val billing = spending.billing(ref)
    val found = billing match
      case Left(problems)            => Chain.Standing.Unready(problems)
      case Right(Billing.Plan(pool)) => planned(ref, pool, look)
      case Right(Billing.Metered(_)) => metered(spending, ref)
    cooling.get(ref).fold(found)(cooldown => cooled(billing, cooldown, found))

  private def cooled(
      billing: Either[Problems, Billing],
      cooldown: ModelCooldown,
      found: Chain.Standing
  ): Chain.Standing =
    found match
      case Chain.Standing.Usable =>
        val plan = billing.toOption
          .collect { case Billing.Plan(pool) => pool }
          .flatMap(PlanPool.named)
        val lifted = plan.exists(pool =>
          cooldown.lift(plans.lastObserved(pool).toOption.flatten, ModelCooldown.PoolUsable.Usable) ==
            ModelCooldown.Lift.Lifted
        )
        if lifted then cooldowns.lift(cooldown).fold(_ => found, _ => found)
        else
          Chain.Standing.Exhausted(
            NonEmptyVector.one(ModelPicker.Problem.Cooling(cooldown.model, cooldown.until)),
            Some(cooldown.until),
            None,
            if plan.isDefined then Chain.PlanBlocked.Blocked else Chain.PlanBlocked.Clear
          )
      case Chain.Standing.Unready(_) | Chain.Standing.Unavailable(_) | Chain.Standing.Exhausted(_, _, _, _) => found

  private def planned(ref: ModelRef, pool: Billing.Pool, look: ModelPicker.Look): Chain.Standing =
    PlanPool.named(pool) match
      case None       => Chain.Standing.Unavailable(ModelPicker.unknown(ref))
      case Some(plan) =>
        val seen = look match
          case ModelPicker.Look.Pick => plans.standing(plan, Some(ref.model), PlanPoolService.Trigger.Pick)
          case ModelPicker.Look.View => plans.view(plan, Some(ref.model))
        seen match
          case Left(problems) => Chain.Standing.Unavailable(problems)
          case Right(view)    =>
            view.login match
              case PlanRefresh.Login.Missing(why) =>
                Chain.Standing.Unavailable(NonEmptyVector.one(ModelPicker.Problem.NoLogin(ref, plan, why)))
              case PlanRefresh.Login.Present | PlanRefresh.Login.Unknown(_) =>
                view.standing.verdict match
                  case PlanStanding.Verdict.Usable(_)           => ready(ref)
                  case PlanStanding.Verdict.Blocked(why, until) =>
                    Chain.Standing.Exhausted(
                      NonEmptyVector.one(ModelPicker.Problem.PlanBlocked(ref, plan, why)),
                      until,
                      Option.when(why.contains(PlanStanding.Why.Held))(pool),
                      Chain.PlanBlocked.Blocked
                    )

  private def metered(spending: Spending, ref: ModelRef): Chain.Standing =
    val now = Spend.At.now(clock)
    spending.counted(ref, Spending.Kind.Turns, None) match
      case Left(problems) => Chain.Standing.Unready(problems)
      case Right(counted) =>
        val keys = counted.map {
          case ReservingClient.Counted.Tokens(cap)          => cap
          case ReservingClient.Counted.BudgetTokens(cap, _) => cap
          case ReservingClient.Counted.Usd(cap)             => cap
        }.toSet
        val spent = admissions
          .standing(now)
          .filter(standing => keys.contains(standing.cap.key) && Admissions.Units.count(standing.available) <= 0)
        NonEmptyVector.from(spent.map(standing => ModelPicker.Problem.Spent(ref, exhaustion(spending, standing)))) match
          case Some(problems) =>
            val frees = spent.map(standing => admissions.frees(standing.cap.key, now))
            Chain.Standing.Exhausted(
              problems,
              if frees.exists(_.isEmpty) then None else frees.flatten.maxByOption(Spend.At.instant),
              None,
              Chain.PlanBlocked.Clear
            )
          case None => ready(ref)

  private def exhaustion(spending: Spending, standing: Admissions.Standing): ModelPicker.Exhaustion =
    val limit = spending.allowances.iterator
      .flatMap(allowance =>
        allowance.limits.iterator
          .filter(limit => Spending.limitKey(allowance.target, limit) == standing.cap.key)
          .map(limit => ModelPicker.AllowanceLimit(limit, allowance.reserve))
      )
      .nextOption()
    ModelPicker.Exhaustion(standing, limit)

  private def ready(ref: ModelRef): Chain.Standing =
    clients.client(ref) match
      case Right(_)       => Chain.Standing.Usable
      case Left(problems) =>
        val limited = problems.toVector.collect {
          case ModelClients.Problem.LimitedUntil(_, _) | ModelClients.Problem.Limited(_, _) => ()
        }
        if limited.nonEmpty then Chain.Standing.Exhausted(problems, None, None, Chain.PlanBlocked.Clear)
        else Chain.Standing.Unready(problems)

object ModelPicker:
  enum Look derives CanEqual:
    case Pick, View

  final case class Picked(choice: Chain.Choice, standings: Vector[(ModelRef, Chain.Standing)])

  final case class AllowanceLimit(limit: Limit, reserve: Allowance.Reserve) derives CanEqual
  final case class AllowanceUse(target: Allowance.Target, limits: Vector[Limit.State]) derives CanEqual
  final case class Exhaustion(standing: Admissions.Standing, allowance: Option[AllowanceLimit]) derives CanEqual

  private def unknown(ref: ModelRef): Problems = NonEmptyVector.one(Problem.Unpicked(ref))

  enum Problem extends KernelProblem derives CanEqual:
    case NoLogin(ref: ModelRef, pool: PlanPool, why: PlanStanding.Reason)
    case PlanBlocked(ref: ModelRef, pool: PlanPool, why: Vector[PlanStanding.Why])
    case Spent(ref: ModelRef, exhaustion: Exhaustion)
    case Cooling(ref: ModelRef, until: Spend.At)
    case Unpicked(ref: ModelRef)

    def outcome: Outcome = this match
      case NoLogin(_, _, _) | PlanBlocked(_, _, _) | Spent(_, _) | Cooling(_, _) => Outcome.Unavailable
      case Unpicked(_)                                                           => Outcome.Usage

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
    clock: Clock
) extends SharedCapability:
  def pick(chain: Chain, fallthrough: Chain.Fallthrough): Either[Problems, ModelPicker.Picked] =
    looked(chain, fallthrough, ModelPicker.Look.Pick)

  def view(chain: Chain, fallthrough: Chain.Fallthrough): Either[Problems, ModelPicker.Picked] =
    looked(chain, fallthrough, ModelPicker.Look.View)

  private def looked(
      chain: Chain,
      fallthrough: Chain.Fallthrough,
      look: ModelPicker.Look
  ): Either[Problems, ModelPicker.Picked] =
    settings.spending.map { spending =>
      admissions.configure(spending.caps)
      val paid = chain.models
        .map(ref => ref -> spending.billing(ref).fold(_ => Chain.Paid.Paid, _.paid))
        .toMap
      val known = look match
        case ModelPicker.Look.Pick => Map.empty[ModelRef, Chain.Standing]
        case ModelPicker.Look.View => chain.models.map(ref => ref -> standing(spending, ref, look)).toMap
      picking(chain, fallthrough, spending, paid, known)
    }

  @tailrec private def picking(
      chain: Chain,
      fallthrough: Chain.Fallthrough,
      spending: Spending,
      paid: Map[ModelRef, Chain.Paid],
      known: Map[ModelRef, Chain.Standing]
  ): ModelPicker.Picked =
    chain.inspect(known, ref => paid.getOrElse(ref, Chain.Paid.Paid), fallthrough) match
      case Chain.Inspection.Need(ref) =>
        picking(chain, fallthrough, spending, paid, known.updated(ref, standing(spending, ref, ModelPicker.Look.Pick)))
      case Chain.Inspection.Chosen(choice) =>
        ModelPicker.Picked(choice, chain.models.flatMap(ref => known.get(ref).map(ref -> _)))

  private def standing(spending: Spending, ref: ModelRef, look: ModelPicker.Look): Chain.Standing =
    spending.billing(ref) match
      case Left(problems)            => Chain.Standing.Unready(problems)
      case Right(Billing.Plan(pool)) => planned(ref, pool, look)
      case Right(Billing.Metered(_)) => metered(spending, ref)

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
        NonEmptyVector.from(spent.map(standing => ModelPicker.Problem.Spent(ref, standing.cap.key))) match
          case Some(problems) =>
            val frees = spent.map(standing => admissions.frees(standing.cap.key, now))
            Chain.Standing.Exhausted(
              problems,
              if frees.exists(_.isEmpty) then None else frees.flatten.maxByOption(Spend.At.instant),
              None,
              Chain.PlanBlocked.Clear
            )
          case None => ready(ref)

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

  private def unknown(ref: ModelRef): Problems = NonEmptyVector.one(Problem.Unpicked(ref))

  enum Problem extends KernelProblem derives CanEqual:
    case NoLogin(ref: ModelRef, pool: PlanPool, why: PlanStanding.Reason)
    case PlanBlocked(ref: ModelRef, pool: PlanPool, why: Vector[PlanStanding.Why])
    case Spent(ref: ModelRef, cap: Admissions.Cap.Key)
    case Unpicked(ref: ModelRef)

    def outcome: Outcome = this match
      case NoLogin(_, _, _) | PlanBlocked(_, _, _) | Spent(_, _) => Outcome.Unavailable
      case Unpicked(_)                                           => Outcome.Usage

package com.histmersion
package domain.automation.scheduler

import domain.automation.managers.Manager
import domain.automation.verified.scheduler.Admission
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import scala.annotation.tailrec

final case class Pass(limits: Pass.Limits):
  def decide(ordered: Vector[Pass.Candidate]): Pass.Decision =
    @tailrec def loop(
        rest: List[Pass.Candidate],
        started: Vector[Manager.Item.Id],
        waiting: Vector[Pass.Waiting],
        pools: Map[Pass.Pool, BigInt],
        managers: Map[Manager.Id, BigInt]
    ): Pass.Decision = rest match
      case Nil               => Pass.Decision(started, waiting)
      case candidate :: tail =>
        val admission = Admission(
          started = BigInt(started.size),
          room = Pass.room(limits),
          pool = pools.getOrElse(
            candidate.pool,
            Pass.Places.counted(limits.poolBusy.getOrElse(candidate.pool, Pass.Places.none))
          ),
          poolCap = limits.poolCaps.get(candidate.pool).fold(Pass.unlimited)(Pass.Places.counted),
          overcommitPercent = Pass.Percent.counted(limits.overcommit),
          manager = managers.getOrElse(
            candidate.manager,
            Pass.Places.counted(limits.managerBusy.getOrElse(candidate.manager, Pass.Places.none))
          ),
          managerCap = limits.managerCaps.get(candidate.manager).fold(Pass.unlimited)(Pass.Places.counted)
        )
        val draining = limits.drain == Pass.Drain.Draining
        if Admission.admits(admission, blocked = candidate.blocked.isDefined, draining = draining) then
          loop(
            tail,
            started :+ candidate.item,
            waiting,
            pools.updated(candidate.pool, admission.pool + 1),
            managers.updated(candidate.manager, admission.manager + 1)
          )
        else
          val why = candidate.blocked.getOrElse(
            if draining then Pass.Why.Draining
            else if admission.started >= admission.room then Pass.Why.NoPlaceFree
            else if admission.pool >= Admission.poolLimit(admission) then Pass.Why.PoolFull(candidate.pool)
            else Pass.Why.ManagerFull(candidate.manager)
          )
          loop(tail, started, waiting :+ Pass.Waiting(candidate.item, why), pools, managers)
    loop(ordered.toList, Vector.empty, Vector.empty, Map.empty, Map.empty)

object Pass:
  type Places = Places.T
  object Places extends Newtype[Int, Pure]:
    def none: Places = Places(0)
    private[scheduler] def counted(places: Places): BigInt = BigInt(unwrap(places).max(0))

  type Percent = Percent.T
  object Percent extends Newtype[Int, Pure]:
    def times(calls: Places): Percent = carry(Places.counted(calls).min(BigInt(Int.MaxValue / 100)).toInt.max(1) * 100)
    private[scheduler] def counted(percent: Percent): BigInt = BigInt(unwrap(percent))

  type Pool = Pool.T
  object Pool extends Newtype[String, Pure]

  enum Drain derives CanEqual:
    case Working, Draining

  enum Why derives CanEqual:
    case Budget
    case Starved
    case Draining
    case WaitsFor
    case ArticlesInProgress
    case UnfinishedGoals
    case PoolFull(pool: Pool)
    case ManagerFull(manager: Manager.Id)
    case NoPlaceFree
    case Busy

  final case class Candidate(item: Manager.Item.Id, manager: Manager.Id, pool: Pool, blocked: Option[Why])
      derives CanEqual

  final case class Limits(
      maxRuns: Places,
      occupied: Places,
      poolCaps: Map[Pool, Places],
      poolBusy: Map[Pool, Places],
      overcommit: Percent,
      managerCaps: Map[Manager.Id, Places],
      managerBusy: Map[Manager.Id, Places],
      drain: Drain
  ) derives CanEqual

  final case class Waiting(item: Manager.Item.Id, why: Why) derives CanEqual

  final case class Decision(started: Vector[Manager.Item.Id], waiting: Vector[Waiting]) derives CanEqual

  private def unlimited: BigInt = BigInt(Int.MaxValue)

  private def room(limits: Limits): BigInt =
    (Places.counted(limits.maxRuns) - Places.counted(limits.occupied)).max(BigInt(0))

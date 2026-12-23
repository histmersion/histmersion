package com.histmersion
package domain.automation.scheduler

import domain.automation.managers.Manager
import domain.automation.subjects.Goal
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Duration, Instant}

object Stalls:
  type Days = Days.T
  object Days extends Newtype[Int, Pure]:
    private[Stalls] def counted(days: Days): Long = unwrap(days).max(0).toLong
    private[Stalls] def of(days: Long): Days = carry(days.min(Int.MaxValue.toLong).toInt)

  enum Code derives CanEqual:
    case Person(waiting: Snapshot.Count)
    case Draining
    case Paused(managers: Vector[Manager.Id])
    case Waiting(why: Pass.Why)
    case Failed(items: Snapshot.Count)
    case NoWork

  enum Unblock derives CanEqual:
    case Decide
    case Undrain
    case Resume
    case RaiseBudget
    case FreeModel
    case ApprovePlan
    case FinishArticles
    case FinishGoals
    case WaitForPlace
    case WaitForWriter
    case Retry
    case AddWork

  final case class Stall(goal: Goal.Slug, idle: Days, code: Code, unblock: Unblock) derives CanEqual

  final case class Report(days: Days, at: Manager.Time, stalls: Vector[Stall]) derives CanEqual

  def unblock(code: Code): Unblock = code match
    case Code.Person(_)    => Unblock.Decide
    case Code.Draining     => Unblock.Undrain
    case Code.Paused(_)    => Unblock.Resume
    case Code.Waiting(why) => waiting(why)
    case Code.Failed(_)    => Unblock.Retry
    case Code.NoWork       => Unblock.AddWork

  def waiting(why: Pass.Why): Unblock = why match
    case Pass.Why.Budget                                                       => Unblock.RaiseBudget
    case Pass.Why.Starved                                                      => Unblock.FreeModel
    case Pass.Why.Draining                                                     => Unblock.Undrain
    case Pass.Why.WaitsFor                                                     => Unblock.ApprovePlan
    case Pass.Why.ArticlesInProgress                                           => Unblock.FinishArticles
    case Pass.Why.UnfinishedGoals                                              => Unblock.FinishGoals
    case Pass.Why.PoolFull(_) | Pass.Why.ManagerFull(_) | Pass.Why.NoPlaceFree => Unblock.WaitForPlace
    case Pass.Why.Busy                                                         => Unblock.WaitForWriter

  def classify(goal: Snapshot.GoalState, waits: Vector[Pass.Why], drain: Pass.Drain): Code =
    if Snapshot.Count.counted(goal.waitingPerson) > 0 then Code.Person(goal.waitingPerson)
    else if drain == Pass.Drain.Draining then Code.Draining
    else if goal.paused.nonEmpty then Code.Paused(goal.paused)
    else
      waits.headOption match
        case Some(why) => Code.Waiting(why)
        case None      =>
          if Snapshot.Count.counted(goal.failed) > 0 && Snapshot.Count.counted(goal.open) == 0 then
            Code.Failed(goal.failed)
          else Code.NoWork

  def report(snapshot: Snapshot, waiting: Map[Goal.Slug, Vector[Pass.Why]], days: Days): Report =
    val limit = Days.counted(days)
    val stalls = snapshot.goals.flatMap { goal =>
      val last = goal.lastProgress.fold(goal.created)(progress => Ordering[Manager.Time].max(progress, goal.created))
      val idle = Duration.between(Instants.of(last), Instants.of(snapshot.at)).toDays
      Option.when(idle >= limit && Snapshot.Count.counted(goal.running) == 0) {
        val code = classify(goal, waiting.getOrElse(goal.goal, Vector.empty), snapshot.drain)
        Stall(goal.goal, Days.of(idle), code, unblock(code))
      }
    }
    Report(days, snapshot.at, stalls)

  private object Instants extends Newtype[Instant, Pure]:
    private[Stalls] def of(time: Manager.Time): Instant = unwrap(lift.carried(time))

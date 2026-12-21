package com.histmersion
package domain.automation.agents

import domain.kernel.creator.Creator
import domain.kernel.problem.{Outcome, Problem, Problems}
import util.database.SharedState
import util.nonempty.NonEmptyVector
import util.runtime.{OwnedWork, Scope, Serial}

import java.time.Duration

import scala.caps.SharedCapability

final class DurableWorker(
    engine: Engine^,
    scope: Scope,
    held: SharedState[Option[Lease]],
    tokens: RunToken.Revocation,
    reporter: DurableWorker.Reporter
)(using Creator)
    extends Lease.Keeper.Owned:
  private val serial = Serial()
  private val active: SharedState[
    Option[(RunService.Record, Engine.Control, OwnedWork[Either[Problems, RunService.Record]]^{scope})]
  ] =
    SharedState(None)

  def tick(): Unit = serial {
    val finished = active.get().fold(false) { (_, _, running) =>
      running.answer match
        case None                                     => false
        case Some(OwnedWork.Answer.Completed(result)) =>
          result.left.foreach(reporter.report)
          true
        case Some(OwnedWork.Answer.Interrupted) => true
        case Some(OwnedWork.Answer.Failed(_))   =>
          reporter.report(NonEmptyVector.one(DurableWorker.Refused.Unexpected))
          true
    }
    if finished then active.set(None)
    if active.get().isEmpty then
      held.get().foreach { lease =>
        engine.pending match
          case Left(problems) => reporter.report(problems)
          case Right(pending) =>
            pending.headOption.foreach { run =>
              val control = Engine.Control()
              val work: OwnedWork[Either[Problems, RunService.Record]]^{scope} =
                OwnedWork.start(engine.execute(lease, run.row.id, control))(using scope)
              active.set(Some((run, control, work)))
            }
      }
  }

  def start(period: Duration): Unit = Scope.every(period)(tick())(using scope)

  def stop(grace: Lease.Keeper.Grace): Either[Problems, Unit] = serial {
    held.set(None)
    val stopped = active.get().map { (run, control, work) =>
      control.stop()
      tokens.revoked(run.row.id)
      work.stop(Lease.Keeper.Grace.duration(grace))
    }
    if stopped.forall(_ == OwnedWork.Stopped.WithinGrace) then
      active.set(None)
      Right(())
    else Left(NonEmptyVector.one(DurableWorker.Refused.StopOverran))
  }

  def reconcile(lease: Lease): Either[Problems, Unit] = engine.reconcile(lease)

  def resume(lease: Lease): Either[Problems, Unit] =
    held.set(Some(lease))
    Right(())

object DurableWorker:
  trait Reporter extends SharedCapability:
    def report(problems: Problems): Unit

  enum Refused extends Problem derives CanEqual:
    case StopOverran, Unexpected
    def outcome: Outcome = Outcome.Fault

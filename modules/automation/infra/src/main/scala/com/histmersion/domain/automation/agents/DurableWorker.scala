package com.histmersion
package domain.automation.agents

import domain.kernel.creator.Creator
import domain.kernel.problem.{Outcome, Problem, Problems}
import util.database.SharedState
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector
import util.runtime.{Live, OwnedWork, Scope, Serial}

import java.time.Duration

import scala.caps.SharedCapability

final class DurableWorker(
    engine: Engine^,
    scope: Scope,
    held: SharedState[Option[Lease]],
    tokens: RunToken.Revocation,
    reporter: DurableWorker.Reporter,
    stoppingGrace: Live[Lease.Keeper.Grace],
    width: Live[Engine.Width] = Live.fixed(Engine.Width.one)
)(using Creator)
    extends Lease.Keeper.Owned:
  private val serial = Serial()
  private val active: SharedState[
    Vector[(RunService.Record, Engine.Control, OwnedWork[Either[Problems, RunService.Record]]^{scope})]
  ] = SharedState(Vector.empty)

  def tick(): Unit = serial {
    held.get().foreach { lease =>
      val stalled = active.get().filter { (record, control, _) =>
        if control.interrupting then
          tokens.revoked(record.row.id)
          true
        else
          engine.watch(lease, record.row.id, control) match
            case Left(problems) =>
              reporter.report(problems)
              false
            case Right(None)    => false
            case Right(Some(_)) =>
              tokens.revoked(record.row.id)
              true
      }
      val stopped = Scope.supervised {
        stalled
          .map((_, _, work) => Scope.fork(work.stop(Lease.Keeper.Grace.duration(stoppingGrace.current))))
          .map(_.join())
      }
      if stopped.contains(OwnedWork.Stopped.Overran) then
        held.set(None)
        reporter.report(NonEmptyVector.one(DurableWorker.Refused.StopOverran))
      if held.get().isDefined then
        engine.resumed(lease) match
          case Left(problems) => reporter.report(problems)
          case Right(found)   => found.refused.foreach(reporter.report)
    }
    val remaining = active.get().filter { (_, _, running) =>
      running.answer match
        case None                                     => true
        case Some(OwnedWork.Answer.Completed(result)) =>
          result.left.foreach(reporter.report)
          false
        case Some(OwnedWork.Answer.Interrupted) => false
        case Some(OwnedWork.Answer.Failed(_))   =>
          reporter.report(NonEmptyVector.one(DurableWorker.Refused.Unexpected))
          false
    }
    active.set(remaining)
    val capacity = width.current
    val available = Engine.Width.available(capacity, remaining)
    if available > 0 then
      held.get().foreach { lease =>
        engine.pending(RunJobs.Limit.lift.rewrapped(capacity)) match
          case Left(problems) => reporter.report(problems)
          case Right(pending) =>
            pending
              .filterNot(run => remaining.exists((before, _, _) => before.row.id == run.row.id))
              .take(available)
              .foreach { run =>
                val control = Engine.Control()
                val work: OwnedWork[Either[Problems, RunService.Record]]^{scope} =
                  OwnedWork.start(engine.execute(lease, run.row.id, control))(using scope)
                active.set(active.get() :+ (run, control, work))
              }
      }
  }

  def start(period: Duration): Unit = Scope.every(period)(tick())(using scope)

  def stop(grace: Lease.Keeper.Grace): Either[Problems, Unit] = serial {
    held.set(None)
    engine.relinquished()
    val stopping = active.get()
    stopping.foreach { (run, control, _) =>
      control.stop()
      tokens.revoked(run.row.id)
    }
    val stopped = Scope.supervised {
      stopping
        .map { (_, _, work) =>
          Scope.fork(work.stop(Lease.Keeper.Grace.duration(grace)))
        }
        .map(_.join())
    }
    if stopped.forall(_ == OwnedWork.Stopped.WithinGrace) then
      active.set(Vector.empty)
      Right(())
    else Left(NonEmptyVector.one(DurableWorker.Refused.StopOverran))
  }

  def reconcile(lease: Lease): Either[Problems, Unit] =
    engine.reconciled(lease).map(_.foreach(reporter.report))

  def resume(lease: Lease): Either[Problems, Unit] =
    held.set(Some(lease))
    Right(())

  def holding: Lease.Keeper.Holding =
    if held.get().isDefined then Lease.Keeper.Holding.Held else Lease.Keeper.Holding.Idle

object DurableWorker:
  trait Reporter extends SharedCapability:
    def report(problems: Problems): Unit

  enum Refused extends Problem derives CanEqual:
    case StopOverran, Unexpected
    def outcome: Outcome = Outcome.Fault

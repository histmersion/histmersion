package com.histmersion
package domain.automation.agents

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import util.database.{SharedMemory, SharedState}
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.numeric.Greater

import java.time.Clock

import scala.caps.SharedCapability

final class Engine(
    runs: RunService,
    journal: StepJournal,
    leases: LeaseService,
    workflows: Engine.Workflows,
    clock: Clock,
    memory: SharedMemory
) extends SharedCapability:
  def start(lease: Lease, request: RunService.Request)(using Creator): Either[Problems, RunService.Record] =
    if workflows.pipelines.contains(request.pipeline) then runs.start(lease, request)
    else Left(NonEmptyVector.one(Engine.Refused.UnknownPipeline(request.pipeline)))

  def pending: Either[Problems, Vector[RunService.Record]] =
    pending(RunJobs.Limit.one)

  def pending(limit: RunJobs.Limit): Either[Problems, Vector[RunService.Record]] =
    runs.queued(workflows.pipelines, limit)

  def execute(
      lease: Lease,
      id: Id[RunJobs.Row],
      control: Engine.Control = Engine.Control()
  ): Either[Problems, RunService.Record] =
    runs.found(id).flatMap { record =>
      if workflows.pipelines.contains(record.row.pipeline) then
        executeQueued(lease, record, control)(using record.row.creator)
      else Left(NonEmptyVector.one(Engine.Refused.UnknownPipeline(record.row.pipeline)))
    }

  private def executeQueued(lease: Lease, record: RunService.Record, control: Engine.Control)(using
      Creator
  ): Either[Problems, RunService.Record] =
    val id = record.row.id
    runs.transition(lease, id, expected = RunState.Queued, to = RunState.Running).flatMap { running =>
      val steps = RunSteps(running, lease, runs, journal, leases, clock, memory.cell(Checkpoint.Seq.first), control)
      control.entered(Checkpoint.Seq.first, RunJobs.Stamp.now(clock))
      val outcome =
        try control.halt.fold(workflows.run(running, steps))(Left(_))
        catch
          case _: InterruptedException =>
            control.stop()
            Left(RunSteps.Halt.Pause(NonEmptyVector.one(Engine.Refused.Interrupted)))
      val state = control.halt.fold(outcome)(Left(_)) match
        case Right(())                    => RunState.Done
        case Left(RunSteps.Halt.Cancel)   => RunState.Cancelled
        case Left(RunSteps.Halt.Fail(_))  => RunState.Failed
        case Left(RunSteps.Halt.Pause(_)) => RunState.Paused
      runs.transition(lease, id, expected = RunState.Running, to = state)
    }

  def reconcile(lease: Lease)(using Creator): Either[Problems, Unit] = runs.reconcile(lease).map(_ => ())

  def interrupted(lease: Lease, id: Id[RunJobs.Row])(using Creator): Either[Problems, RunService.Record] =
    runs.transition(lease, id, expected = RunState.Running, to = RunState.Paused)

object Engine:
  type Width = Width.T
  object Width extends Newtype[Int, Greater[0]]:
    def one: Width = Width(1)
    private[agents] def available[A](width: Width, occupied: Vector[A]): Int =
      Math.max(0, unwrap(width) - occupied.size)

  final class Control:
    private val requested = SharedState(Option.empty[Control.Stopping])
    private val alive = SharedState(Option.empty[Control.Beat])

    def halt: Option[RunSteps.Halt] = requested.get().map(_.halt)
    def stopping: Option[Control.Stopping] = requested.get()
    def lastBeat: Option[Control.Beat] = alive.get()

    def entered(seq: Checkpoint.Seq, now: RunJobs.Stamp): Unit = alive.set(Some(Control.Beat(seq, now)))

    def beat(now: RunJobs.Stamp): Unit =
      val _ = alive.updateAndGet(_.map(before => Control.Beat(before.seq, now)))

    def request(halt: RunSteps.Halt, resumeAt: Option[RunJobs.Stamp]): Unit =
      val next = Control.Stopping(halt, resumeAt)
      val _ = requested.updateAndGet { current =>
        if halt == RunSteps.Halt.Cancel then Some(next) else current.orElse(Some(next))
      }

    def stop(): Unit =
      request(RunSteps.Halt.Pause(NonEmptyVector.one(Refused.Interrupted)), None)

    private[agents] def admitted: Either[Problems, Unit] =
      halt match
        case None                                => Right(())
        case Some(RunSteps.Halt.Pause(problems)) => Left(problems)
        case Some(RunSteps.Halt.Fail(problems))  => Left(problems)
        case Some(RunSteps.Halt.Cancel)          => Left(NonEmptyVector.one(Refused.Interrupted))

  object Control:
    final case class Beat(seq: Checkpoint.Seq, at: RunJobs.Stamp) derives CanEqual
    final case class Stopping(halt: RunSteps.Halt, resumeAt: Option[RunJobs.Stamp]) derives CanEqual

  trait Workflows extends SharedCapability:
    def pipelines: Set[RunJobs.Pipeline]
    def run(record: RunService.Record, steps: RunSteps): Either[RunSteps.Halt, Unit]

  enum Refused extends Problem derives CanEqual:
    case UnknownPipeline(pipeline: RunJobs.Pipeline)
    case Interrupted
    def outcome: Outcome = this match
      case UnknownPipeline(_) => Outcome.Usage
      case Interrupted        => Outcome.Unavailable

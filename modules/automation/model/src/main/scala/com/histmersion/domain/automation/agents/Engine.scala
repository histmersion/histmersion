package com.histmersion
package domain.automation.agents

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import util.database.{SharedMemory, SharedState}
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.numeric.Greater

import java.time.Clock

import scala.caps.SharedCapability

final class Engine(
    runs: RunService,
    journal: StepJournal,
    leases: LeaseService,
    workflows: Engine.Workflows,
    clock: Clock,
    memory: SharedMemory,
    errors: RunErrors,
    supervision: Live[RunWatchdog.Settings]
) extends SharedCapability:
  def start(lease: Lease, request: RunService.Request)(using Creator): Either[Problems, RunService.Record] =
    if workflows.pipelines.contains(request.pipeline) then enqueue(lease)(runs.start(lease, request))
    else Left(NonEmptyVector.one(Engine.Refused.UnknownPipeline(request.pipeline)))

  private def enqueue(lease: Lease)(
      create: => Either[Problems, RunService.Record]
  ): Either[Problems, RunService.Record] =
    var retained = Option.empty[RunService.Record]
    var accepted = false
    try
      val result = leases.fenced(lease) {
        create.flatMap { record =>
          retained = Some(record)
          workflows.queued(record).map(_ => record)
        }
      }
      accepted = result.isRight
      result
    finally if !accepted then retained.foreach(workflows.released)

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
    runs
      .publishing(lease, id) { current =>
        runs.moved(
          lease,
          id,
          expected = RunState.Queued,
          to = RunState.Running,
          RunService.Change(
            specification = None,
            observed = Some(current.row.observed.modify(_.error).setTo(None).modify(_.resumeAt).setTo(None))
          )
        )
      }
      .flatMap(active => executeActive(lease, active, control))

  private def executeActive(lease: Lease, running: RunService.Record, control: Engine.Control)(using
      Creator
  ): Either[Problems, RunService.Record] =
    try executeRetained(lease, running, control)
    finally workflows.released(running)

  private def executeRetained(lease: Lease, running: RunService.Record, control: Engine.Control)(using
      Creator
  ): Either[Problems, RunService.Record] =
    val id = running.row.id
    val steps = RunSteps(running, lease, runs, journal, leases, clock, memory.cell(Checkpoint.Seq.first), control)
    control.entered(Checkpoint.Seq.first, RunJobs.Stamp.now(clock))
    val outcome =
      try control.halt.fold(workflows.run(running, steps))(Left(_))
      catch
        case _: InterruptedException =>
          control.stop()
          Left(RunSteps.Halt.Pause(NonEmptyVector.one(Engine.Refused.Interrupted)))
    runs.publishing(lease, id) { current =>
      val settled = control.halt.fold(outcome)(Left(_))
      val state = settled match
        case Right(())                    => RunState.Done
        case Left(RunSteps.Halt.Cancel)   => RunState.Cancelled
        case Left(RunSteps.Halt.Fail(_))  => RunState.Failed
        case Left(RunSteps.Halt.Pause(_)) => RunState.Paused
      val error = settled.left.toOption.map(errors.halted)
      val now = RunJobs.Stamp.now(clock)
      val automatic = RunJobs.Origin.mode(running.row.specification.origin) == RunJobs.Origin.Mode.Automatic
      val interrupted = settled.left.toOption.exists {
        case RunSteps.Halt.Pause(problems)                => problems.toVector.contains(Engine.Refused.Interrupted)
        case RunSteps.Halt.Cancel | RunSteps.Halt.Fail(_) => false
      }
      val resumeAt = control.stopping
        .flatMap(_.resumeAt)
        .orElse(
          Option.when(automatic && interrupted)(RunJobs.Stamp.after(now, supervision.current.interruptedResume))
        )
      runs.moved(
        lease,
        id,
        expected = RunState.Running,
        to = state,
        RunService.Change(
          specification = None,
          observed = Some(
            current.row.observed
              .modify(_.error)
              .setTo(error)
              .modify(_.progress)
              .using(previous => Option.when(state == RunState.Done)(previous).flatten)
              .modify(_.resumeAt)
              .setTo(resumeAt)
              .modify(_.heartbeat)
              .using(previous => control.lastBeat.map(_.at).orElse(previous))
          )
        )
      )
    }

  def reconcile(lease: Lease)(using Creator): Either[Problems, Unit] =
    workflows.recovered()
    val now = RunJobs.Stamp.now(clock)
    val after = RunJobs.Stamp.after(now, supervision.current.interruptedResume)
    val error = errors.interrupted
    runs
      .reconcile(
        lease,
        record =>
          record.row.observed
            .modify(_.progress)
            .setTo(None)
            .modify(_.error)
            .setTo(Some(error))
            .modify(_.resumeAt)
            .setTo(
              Option.when(
                RunJobs.Origin.mode(record.row.specification.origin) == RunJobs.Origin.Mode.Automatic
              )(after)
            )
      )
      .map(_ => ())

  def relinquished(): Unit = workflows.recovered()

  def resumeDue(lease: Lease)(using Creator): Either[Problems, Unit] =
    val now = RunJobs.Stamp.now(clock)
    runs.listed.flatMap { records =>
      records
        .filter(record =>
          record.state == RunState.Paused && workflows.pipelines.contains(record.row.pipeline) &&
            record.row.observed.resumeAt.exists(at => summon[Ordering[RunJobs.Stamp]].lteq(at, now))
        )
        .foldLeft[Either[Problems, Unit]](Right(())) { (before, record) =>
          before.flatMap { _ =>
            enqueue(lease) {
              runs.publishing(lease, record.row.id) { current =>
                runs.moved(
                  lease,
                  record.row.id,
                  expected = RunState.Paused,
                  to = RunState.Queued,
                  RunService.Change(
                    specification = None,
                    observed = Some(current.row.observed.modify(_.resumeAt).setTo(None).modify(_.error).setTo(None))
                  )
                )
              }
            }
              .map(_ => ())
          }
        }
    }

  def watch(lease: Lease, id: Id[RunJobs.Row], control: Engine.Control)(using
      Creator
  ): Either[Problems, Option[RunWatchdog.Decision]] =
    runs.publishing(lease, id) { record =>
      if record.state != RunState.Running || control.halt.isDefined then Right(None)
      else
        control.lastBeat match
          case None       => Right(None)
          case Some(beat) =>
            RunWatchdog.check(record, beat, RunJobs.Stamp.now(clock), supervision.current) match
              case Some(decision) =>
                control.request(decision.halt, decision.resumeAt)
                val error = errors.halted(decision.halt)
                runs
                  .observed(lease, id)(
                    _.modify(_.warnings)
                      .using(_ :+ decision.warning)
                      .modify(_.error)
                      .setTo(Some(error))
                      .modify(_.resumeAt)
                      .setTo(decision.resumeAt)
                      .modify(_.heartbeat)
                      .setTo(Some(beat.at))
                  )
                  .map(_ => Some(decision))
              case None =>
                val persist = record.row.observed.heartbeat.forall(previous =>
                  RunJobs.Stamp.elapsed(since = previous, now = beat.at).compareTo(supervision.current.heartbeat) >= 0
                )
                if persist then runs.observed(lease, id)(_.modify(_.heartbeat).setTo(Some(beat.at))).map(_ => None)
                else Right(None)
    }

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
    def queued(record: RunService.Record): Either[Problems, Unit] =
      val _ = record
      Right(())
    def released(record: RunService.Record): Unit =
      val _ = record
    def recovered(): Unit = ()
    def run(record: RunService.Record, steps: RunSteps): Either[RunSteps.Halt, Unit]

  enum Refused extends Problem derives CanEqual:
    case UnknownPipeline(pipeline: RunJobs.Pipeline)
    case Interrupted
    def outcome: Outcome = this match
      case UnknownPipeline(_) => Outcome.Usage
      case Interrupted        => Outcome.Unavailable

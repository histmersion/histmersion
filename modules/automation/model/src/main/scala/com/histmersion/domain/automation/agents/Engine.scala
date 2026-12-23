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
import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.Greater

import java.time.Clock

import scala.annotation.tailrec
import scala.caps.SharedCapability
import scala.util.control.NonFatal

final class Engine(
    runs: RunService,
    journal: StepJournal,
    leases: LeaseService,
    workflows: Engine.Workflows,
    clock: Clock,
    memory: SharedMemory,
    errors: RunErrors,
    supervision: Live[RunWatchdog.Settings],
    retention: Live[Option[RunRetention]] = Live.fixed(None),
    approvals: Option[RunApprovals] = None,
    drain: Engine.Drain = Engine.Drain.never
) extends SharedCapability:
  private val active = memory.cell(Map.empty[Id[RunJobs.Row], Engine.Control])
  private val admissions = memory.cell(Map.empty[Id[RunJobs.Row], Engine.Admission])
  private val prunedAt = memory.cell(Option.empty[RunJobs.Stamp])

  def prune(lease: Lease)(using Creator): Either[Problems, Unit] = retention.current match
    case None         => Right(())
    case Some(policy) =>
      leases.fenced(lease) {
        val now = RunJobs.Stamp.now(clock)
        val previous = prunedAt.get()
        val due = previous.forall(at => RunJobs.Stamp.elapsed(since = at, now = now).compareTo(policy.every) >= 0)
        if due && prunedAt.compareAndSet(before = previous, after = Some(now)) then
          journal.prune(lease, policy.before(now)).map(_ => ())
        else Right(())
      }

  def pipelines: Set[RunJobs.Pipeline] = workflows.pipelines

  def start(lease: Lease, request: RunService.Request)(using Creator): Either[Problems, RunService.Record] =
    admit(request).flatMap(admitted => started(lease, admitted)(_ => Right(())))

  def admit(request: RunService.Request): Either[Problems, Engine.Admitted] =
    if workflows.pipelines.contains(request.pipeline) then
      workflows.validate(request).map { validated =>
        val specified = validated.modify(_.specification).setTo(workflows.specification(validated))
        Engine.Admitted(
          workflows
            .version(validated.pipeline)
            .fold(specified)(version => specified.modify(_.specification.version).setTo(Some(version)))
        )
      }
    else Left(NonEmptyVector.one(Engine.Refused.UnknownPipeline(request.pipeline)))

  def started[C^](lease: Lease, admitted: Engine.Admitted)(
      follow: (RunService.Record -> Either[Problems, Unit])^{C}
  )(using Creator): Either[Problems, RunService.Record] =
    enqueue(lease, follow)(runs.start(lease, admitted.request))

  private def enqueue(lease: Lease)(
      create: => Either[Problems, RunService.Record]
  ): Either[Problems, RunService.Record] = enqueue(lease, _ => Right(()))(create)

  private def enqueue[C^](lease: Lease, follow: (RunService.Record -> Either[Problems, Unit])^{C})(
      create: => Either[Problems, RunService.Record]
  ): Either[Problems, RunService.Record] =
    var retained = Option.empty[RunService.Record]
    var receipt = Option.empty[Engine.Admission]
    var accepted = false
    try
      val result = leases.fenced(lease) {
        create
          .flatMap { record =>
            if record.state != RunState.Queued then Right(record)
            else
              retained = Some(record)
              workflows.queued(record).map { admitted =>
                receipt = admitted
                admitted.foreach { held =>
                  val _ = admissions.updateAndGet(_.updated(record.row.id, held))
                }
                record
              }
          }
          .flatMap(record => follow(record).map(_ => record))
      }
      accepted = result.isRight
      result
    finally if !accepted then retained.foreach(record => release(record, receipt))

  private def release(record: RunService.Record, receipt: Option[Engine.Admission]): Unit =
    receipt.foreach { held =>
      val _ = admissions.updateAndGet { current =>
        if current.get(record.row.id).contains(held) then current.removed(record.row.id) else current
      }
    }
    workflows.released(record, receipt)

  def pending: Either[Problems, Vector[RunService.Record]] =
    pending(RunJobs.Limit.one)

  def pending(limit: RunJobs.Limit): Either[Problems, Vector[RunService.Record]] =
    runs.queued(workflows.pipelines, limit)

  def control(lease: Lease, id: Id[RunJobs.Row], action: Engine.Action, budget: Engine.Budget)(using
      Creator
  ): Either[Problems, RunService.Record] = action match
    case Engine.Action.Resume =>
      val supported = workflows.pipelines
      enqueue(lease) {
        runs.publishing(lease, id) { record =>
          if record.state != RunState.Paused then Engine.refusedControl(record, action)
          else if !supported.contains(record.row.pipeline) then
            Left(NonEmptyVector.one(Engine.Refused.UnknownPipeline(record.row.pipeline)))
          else
            runs.moved(
              lease,
              id,
              expected = RunState.Paused,
              to = RunState.Queued,
              RunService.Change(
                specification = Some(
                  record.row.specification
                    .modify(_.budgetUsd)
                    .using(previous => budget.usd.orElse(previous))
                    .modify(_.budgetTokens)
                    .using(previous => budget.tokens.orElse(previous))
                ),
                observed = Some(record.row.observed.modify(_.error).setTo(None).modify(_.resumeAt).setTo(None))
              )
            )
        }
      }
    case Engine.Action.Pause | Engine.Action.Cancel =>
      runs
        .publishing(lease, id) { record =>
          val receipt = admissions.get().get(id)
          val changed = record.state match
            case RunState.Running =>
              active.get().get(id).toRight(NonEmptyVector.one(Engine.Refused.NotOwned(id))).map { control =>
                action match
                  case Engine.Action.Pause =>
                    control.request(RunSteps.Halt.Pause(NonEmptyVector.one(Engine.Refused.Requested)), None)
                  case Engine.Action.Cancel => control.request(RunSteps.Halt.Cancel, None)
                  case Engine.Action.Resume => ()
                record
              }
            case RunState.Queued | RunState.Paused | RunState.Waiting =>
              if action == Engine.Action.Pause && record.state != RunState.Queued then
                Engine.refusedControl(record, action)
              else
                val halt = if action == Engine.Action.Cancel then RunSteps.Halt.Cancel
                else RunSteps.Halt.Pause(NonEmptyVector.one(Engine.Refused.Unstarted))
                runs.moved(
                  lease,
                  id,
                  expected = record.state,
                  to = if action == Engine.Action.Cancel then RunState.Cancelled else RunState.Paused,
                  RunService.Change(
                    specification = None,
                    observed = Some(
                      record.row.observed
                        .modify(_.error)
                        .setTo(Some(errors.halted(halt)))
                        .modify(_.progress)
                        .setTo(None)
                        .modify(_.resumeAt)
                        .setTo(None)
                    )
                  )
                )
            case RunState.Done | RunState.Failed | RunState.Cancelled => Engine.refusedControl(record, action)
          changed.flatMap { after =>
            val closed = if action == Engine.Action.Cancel then
              approvals.fold[Either[Problems, Unit]](Right(()))(
                _.close(after)
              )
            else Right(())
            closed.map(_ => after -> receipt)
          }
        }
        .map { (record, receipt) =>
          if record.state != RunState.Running then release(record, receipt)
          record
        }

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
    try
      runs
        .publishing(lease, id) { current =>
          runs
            .moved(
              lease,
              id,
              expected = RunState.Queued,
              to = RunState.Running,
              RunService.Change(
                specification = None,
                observed = Some(current.row.observed.modify(_.error).setTo(None).modify(_.resumeAt).setTo(None))
              )
            )
            .map { running =>
              val _ = active.updateAndGet(_.updated(id, control))
              (running, admissions.get().get(id))
            }
        }
        .flatMap((running, receipt) => executeActive(lease, running, control, receipt))
    finally
      val _ =
        active.updateAndGet(current => if current.get(id).exists(_ eq control) then current.removed(id) else current)

  private def executeActive(
      lease: Lease,
      running: RunService.Record,
      control: Engine.Control,
      receipt: Option[Engine.Admission]
  )(using
      Creator
  ): Either[Problems, RunService.Record] =
    try executeRetained(lease, running, control).flatMap(record => prune(lease).map(_ => record))
    finally release(running, receipt)

  private def executeRetained(lease: Lease, running: RunService.Record, control: Engine.Control)(using
      Creator
  ): Either[Problems, RunService.Record] =
    val id = running.row.id
    val steps =
      RunSteps(
        running,
        lease,
        runs,
        journal,
        leases,
        clock,
        memory.cell(Checkpoint.Seq.first),
        errors,
        control,
        approvals
      )
    control.entered(Checkpoint.Seq.first, RunJobs.Stamp.now(clock))
    val outcome =
      try control.halt.fold(workflows.run(running, steps))(Left(_))
      catch
        case _: InterruptedException =>
          control.stop()
          Left(RunSteps.Halt.Pause(NonEmptyVector.one(Engine.Refused.Interrupted)))
        case NonFatal(failure) => Left(RunSteps.Halt.Fail(errors.unexpected(failure)))
    runs.publishing(lease, id) { current =>
      val settled = control.settled(outcome)
      val state = settled match
        case Right(())                       => RunState.Done
        case Left(RunSteps.Halt.Cancel)      => RunState.Cancelled
        case Left(RunSteps.Halt.Fail(_))     => RunState.Failed
        case Left(RunSteps.Halt.Pause(_, _)) => RunState.Paused
        case Left(RunSteps.Halt.Wait(_))     => RunState.Waiting
      val error = settled.left.toOption.map(errors.halted)
      val now = RunJobs.Stamp.now(clock)
      val automatic = RunJobs.Origin.mode(running.row.specification.origin) == RunJobs.Origin.Mode.Automatic
      val interrupted = settled.left.toOption.exists {
        case RunSteps.Halt.Pause(problems, _) => problems.toVector.contains(Engine.Refused.Interrupted)
        case RunSteps.Halt.Cancel | RunSteps.Halt.Fail(_) | RunSteps.Halt.Wait(_) => false
      }
      val resumeAt = control.stopping
        .fold(settled.left.toOption.flatMap {
          case RunSteps.Halt.Pause(_, until)                                        => until
          case RunSteps.Halt.Cancel | RunSteps.Halt.Fail(_) | RunSteps.Halt.Wait(_) => None
        })(_.resumeAt)
        .orElse(
          Option.when(automatic && interrupted && (control.stopping.isEmpty || control.interrupting))(
            RunJobs.Stamp.after(now, supervision.current.interruptedResume)
          )
        )
      val closed = if state == RunState.Cancelled then
        approvals.fold[Either[Problems, Unit]](Right(()))(_.close(current))
      else Right(())
      closed.flatMap(_ =>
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
      )
    }

  def reconcile(lease: Lease)(using Creator): Either[Problems, Unit] =
    reconciled(lease).flatMap(unreadable =>
      NonEmptyVector.from(unreadable.flatMap(_.toVector)).fold[Either[Problems, Unit]](Right(()))(Left(_))
    )

  def reconciled(lease: Lease)(using Creator): Either[Problems, Vector[Problems]] =
    relinquished()
    val now = RunJobs.Stamp.now(clock)
    val after = RunJobs.Stamp.after(now, supervision.current.interruptedResume)
    val error = errors.interrupted
    runs
      .reconciled(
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
      .flatMap(found => prune(lease).map(_ => found.unreadable))

  def relinquished(): Unit =
    admissions.set(Map.empty)
    prunedAt.set(None)
    workflows.recovered()

  def resumeDue(lease: Lease)(using Creator): Either[Problems, Unit] =
    resumed(lease).flatMap(found =>
      NonEmptyVector.from(found.refused.flatMap(_.toVector)).fold[Either[Problems, Unit]](Right(()))(Left(_))
    )

  def resumed(lease: Lease)(using Creator): Either[Problems, Engine.Resumed] =
    drain.standing.flatMap {
      case Engine.Drain.Standing.Draining => Right(Engine.Resumed.none)
      case Engine.Drain.Standing.Working  =>
        runs.due(workflows.pipelines, RunJobs.Stamp.now(clock)).map { found =>
          @tailrec def loop(
              rest: List[RunService.Record],
              requeued: Vector[Id[RunJobs.Row]],
              refused: Vector[Problems]
          ): Engine.Resumed =
            rest match
              case Nil            => Engine.Resumed(requeued, refused)
              case record :: more =>
                resumedOne(lease, record) match
                  case Left(problems) => loop(more, requeued, refused :+ problems)
                  case Right(queued)  => loop(more, requeued ++ queued.toVector, refused)
          loop(found.records.toList, Vector.empty, found.unreadable)
        }
    }

  private def resumedOne(lease: Lease, record: RunService.Record)(using
      Creator
  ): Either[Problems, Option[Id[RunJobs.Row]]] =
    val ready = if record.state == RunState.Waiting then
      approvals.fold[Either[Problems, Boolean]](Right(false))(_.ready(record))
    else Right(true)
    ready.flatMap { proceed =>
      if !proceed then Right(None)
      else
        enqueue(lease) {
          runs.publishing(lease, record.row.id) { current =>
            if current.state != record.state then Right(current)
            else
              runs.moved(
                lease,
                record.row.id,
                expected = record.state,
                to = RunState.Queued,
                RunService.Change(
                  specification = None,
                  observed = Some(current.row.observed.modify(_.resumeAt).setTo(None).modify(_.error).setTo(None))
                )
              )
          }
        }.map(after => Option.when(after.state == RunState.Queued)(after.row.id))
    }

  def watch(lease: Lease, id: Id[RunJobs.Row], control: Engine.Control)(using
      Creator
  ): Either[Problems, Option[RunWatchdog.Decision]] =
    runs.publishing(lease, id) { record =>
      if record.state != RunState.Running || !control.watching then Right(None)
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
  private def refusedControl(record: RunService.Record, action: Action): Either[Problems, RunService.Record] =
    Left(NonEmptyVector.one(Refused.NotNow(record.row.id, record.state, action)))

  enum Action derives CanEqual:
    case Pause, Resume, Cancel

  final case class Admitted private[agents] (request: RunService.Request) derives CanEqual

  final case class Resumed(requeued: Vector[Id[RunJobs.Row]], refused: Vector[Problems]) derives CanEqual

  object Resumed:
    def none: Resumed = Resumed(Vector.empty, Vector.empty)

  trait Drain extends SharedCapability:
    def standing: Either[Problems, Drain.Standing]

  object Drain:
    enum Standing derives CanEqual:
      case Working, Draining

    def never: Drain = new Drain:
      def standing: Either[Problems, Standing] = Right(Standing.Working)

  type Admission = Admission.T
  object Admission extends Newtype[BigInt, Pure]

  final case class Budget(usd: Option[RunJobs.BudgetUsd], tokens: Option[RunJobs.BudgetTokens]) derives CanEqual

  object Budget:
    def unchanged: Budget = Budget(usd = None, tokens = None)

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

    def entered(seq: Checkpoint.Seq, now: RunJobs.Stamp): Unit =
      if halt.isEmpty then alive.set(Some(Control.Beat(seq, now)))

    def beat(now: RunJobs.Stamp): Unit =
      if watching then
        val _ = alive.updateAndGet(_.map(before => Control.Beat(before.seq, now)))

    def request(halt: RunSteps.Halt, resumeAt: Option[RunJobs.Stamp]): Unit =
      val next = Control.Stopping(halt, resumeAt)
      val _ = requested.updateAndGet { current =>
        if halt == RunSteps.Halt.Cancel || current.exists(before => Control.cooperative(before.halt)) then Some(next)
        else current.orElse(Some(next))
      }

    def stop(): Unit =
      request(RunSteps.Halt.Pause(NonEmptyVector.one(Refused.Interrupted)), None)

    private[agents] def admitted: Either[Problems, Unit] =
      halt match
        case None                                   => Right(())
        case Some(RunSteps.Halt.Pause(problems, _)) => Left(problems)
        case Some(RunSteps.Halt.Fail(problems))     => Left(problems)
        case Some(RunSteps.Halt.Cancel)             => Left(NonEmptyVector.one(Refused.Interrupted))
        case Some(RunSteps.Halt.Wait(_))            => Left(NonEmptyVector.one(Refused.Interrupted))

    private[agents] def continuing: Either[Problems, Unit] = if watching then Right(()) else admitted

    private[agents] def watching: Boolean = halt.forall(Control.cooperative)

    private[agents] def interrupting: Boolean = !watching

    private[agents] def settled(outcome: Either[RunSteps.Halt, Unit]): Either[RunSteps.Halt, Unit] =
      if interrupting then halt.fold(outcome)(Left(_))
      else
        (outcome, halt) match
          case (Left(RunSteps.Halt.Fail(problems)), Some(stop)) =>
            problems.toVector match
              case Vector(Refused.Requested) => Left(stop)
              case _                         => outcome
          case _ => outcome

  object Control:
    final case class Beat(seq: Checkpoint.Seq, at: RunJobs.Stamp) derives CanEqual
    final case class Stopping(halt: RunSteps.Halt, resumeAt: Option[RunJobs.Stamp]) derives CanEqual

    private def cooperative(halt: RunSteps.Halt): Boolean = halt match
      case RunSteps.Halt.Pause(problems, _) =>
        problems.toVector match
          case Vector(Refused.Requested) => true
          case _                         => false
      case RunSteps.Halt.Cancel | RunSteps.Halt.Fail(_) | RunSteps.Halt.Wait(_) => false

  trait Workflows extends SharedCapability:
    def pipelines: Set[RunJobs.Pipeline]
    def specification(request: RunService.Request): RunJobs.Specification = request.specification
    def validate(request: RunService.Request): Either[Problems, RunService.Request] = Right(request)
    def version(pipeline: RunJobs.Pipeline): Option[RunJobs.Version] =
      val _ = pipeline
      None
    def queued(record: RunService.Record): Either[Problems, Option[Admission]] =
      val _ = record
      Right(None)
    def released(record: RunService.Record, receipt: Option[Admission]): Unit =
      val _ = (record, receipt)
    def recovered(): Unit = ()
    def run(record: RunService.Record, steps: RunSteps): Either[RunSteps.Halt, Unit]

  enum Refused extends Problem derives CanEqual:
    case UnknownPipeline(pipeline: RunJobs.Pipeline)
    case Interrupted, Requested, Unstarted
    case NotNow(run: Id[RunJobs.Row], state: RunState, action: Action)
    case NotOwned(run: Id[RunJobs.Row])
    def outcome: Outcome = this match
      case UnknownPipeline(_)                                => Outcome.Usage
      case Interrupted | Requested | Unstarted | NotOwned(_) => Outcome.Unavailable
      case NotNow(_, _, _)                                   => Outcome.Conflict

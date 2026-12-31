package com.histmersion
package server

import domain.automation.autopilot.{AutopilotPolicy, AutopilotService}
import domain.automation.workflows.Housework
import domain.automation.worklists.{QueueItem, QueueService}
import domain.kernel.creator.Creator
import domain.kernel.principal.{Principal, SystemRole}
import domain.kernel.problem.Problems
import kernel.Newtype
import operations.grant.{Authorizer, Grant}
import util.data.backup.{Backup, BackupJobs}
import util.data.checks.{Fixed, LintService}
import util.data.maintenance.Permit
import util.runtime.Live

import io.github.iltotore.iron.constraint.any.Pure

import java.time.Clock
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicReference

import scala.caps.SharedCapability

final class Housekeeping(every: Live[Housekeeping.Every]) extends Housework.Busy:
  private val waiting = LinkedBlockingQueue[Housekeeping.Chore]()
  private val pending: AtomicReference[Vector[Housekeeping.Chore]] = AtomicReference(Vector.empty)

  def quiet: Housework.Quiet =
    if pending.get().isEmpty then Housework.Quiet.Idle else Housework.Quiet.Busy(Housekeeping.Words.stillRunning)

  def entries: Vector[Housework] = Housekeeping.Chore.values.toVector.map(entry)

  def run(work: Housekeeping.Work^): Unit =
    while true do next(work)

  def next(work: Housekeeping.Work^): Unit =
    val chore = waiting.take()
    try work.done(chore)
    finally
      val _ = pending.updateAndGet(_.filterNot(_ == chore))

  private def entry(chore: Housekeeping.Chore): Housework = new Housework:
    def name: Housework.Name = chore.name
    def cadence: Housework.Cadence = Housework.Cadence.Stamped(chore.stamp)
    def due(facts: Housework.Facts): Housework.Due = Housework.periodic(facts, every.current.of(chore))
    def run(facts: Housework.Facts): Either[Problems, Housework.Done] =
      val _ = pending.updateAndGet(_ :+ chore)
      val _ = waiting.add(chore)
      Right(Housework.Done.Enqueued(Housekeeping.Words.started(chore)))

object Housekeeping:
  enum Chore(val name: Housework.Name, val stamp: AutopilotService.Cadence) derives CanEqual:
    case Backup extends Chore(Housework.Name("backup"), AutopilotService.Cadence.Backup)
    case Lint extends Chore(Housework.Name("lint"), AutopilotService.Cadence.Lint)

  final case class Every(backup: AutopilotPolicy.Hours, lint: AutopilotPolicy.Hours) derives CanEqual:
    def of(chore: Chore): AutopilotPolicy.Hours = chore match
      case Chore.Backup => backup
      case Chore.Lint   => lint

  object Every:
    def never: Every = Every(backup = AutopilotPolicy.Hours(0), lint = AutopilotPolicy.Hours(0))

  trait Work extends SharedCapability:
    def done(chore: Chore): Unit

  trait Failures extends SharedCapability:
    def unrecorded(chore: Chore, problems: Problems): Unit

  final class Maintenance(permit: Permit, house: Housework.Busy) extends Housework.Busy, SharedCapability:
    def quiet: Housework.Quiet =
      permit.active.fold(house.quiet)(operation => Housework.Quiet.Busy(Words.held(operation)))

  final class Jobs(
      backups: BackupJobs,
      settings: Live[Backup.Settings],
      lint: LintService,
      authorizer: Authorizer,
      queues: QueueService,
      clock: Clock,
      failures: Failures
  ) extends Work:
    private val principal = Principal.System(SystemRole.Housekeeping)

    def done(chore: Chore): Unit =
      val line = chore match
        case Chore.Backup => Words.backedUp(backup())
        case Chore.Lint   => Words.linted(fixed())
      queues
        .addition(
          QueueItem.Addition(
            list = QueueItem.List.Log,
            text = line,
            topic = Some(QueueItem.Topic.day(clock)),
            status = QueueItem.Status.Open,
            reason = None,
            createdAt = None,
            goal = None,
            job = None
          )
        )(using creator)
        .left
        .foreach(problems => failures.unrecorded(chore, problems))

    private def backup(): Either[Problems, Backup.Status] =
      authorizer
        .lend(Grant.DataBackup, principal) {
          val current = settings.current
          backups.start(Backup.Time.now(clock), current.keep, current.timeout)
        }
        .flatten

    private def fixed(): Either[Problems, Fixed] =
      authorizer.lend(Grant.LintFix, principal)(lint.fix(Vector.empty)).flatten

  def creator: Creator = Creator.Automated(
    Creator.Part.Known(Creator.Plugin("engine")),
    Creator.Part.Known(Creator.Workflow("autopilot")),
    Creator.Part.Known(Creator.Agent.Code),
    Creator.Part.Known(Creator.Surface.Internal)
  )

  private[server] object Words extends Newtype[String, Pure]:
    private[server] def stillRunning: Housework.Note = Housework.Note("housekeeping is still running")
    private[server] def started(chore: Chore): Housework.Note = chore match
      case Chore.Backup => Housework.Note("backup started")
      case Chore.Lint   => Housework.Note("lint --fix started")
    private[server] def held(operation: Permit.Operation): Housework.Note = operation match
      case Permit.Operation.Backup  => Housework.Note("the maintenance lock is held by backup")
      case Permit.Operation.Restore => Housework.Note("the maintenance lock is held by restore")
      case Permit.Operation.Vacuum  => Housework.Note("the maintenance lock is held by vacuum")
      case Permit.Operation.Reindex => Housework.Note("the maintenance lock is held by reindex")
      case Permit.Operation.Bundle  => Housework.Note("the maintenance lock is held by bundle")
    private[server] def backedUp(found: Either[Problems, Backup.Status]): QueueItem.Text = line(found match
      case Left(problems)                    => s"autopilot: the scheduled backup failed: ${problems.toString}"
      case Right(Backup.Status.Done(result)) =>
        val pruned = result.pruned.map(text(_))
        s"autopilot: backup ${text(result.file)} (${Numbers.shown(result.bytes)} bytes)" +
          (if pruned.isEmpty then "" else s"; pruned ${pruned.mkString(", ")}")
      case Right(Backup.Status.Running(file, _)) =>
        s"autopilot: the scheduled backup ${text(file)} is still running"
      case Right(Backup.Status.Failed(file, _, problems)) =>
        s"autopilot: the scheduled backup ${text(file)} failed: ${problems.toString}")
    private[server] def linted(found: Either[Problems, Fixed]): QueueItem.Text = line(found match
      case Left(problems) => s"autopilot: the scheduled lint --fix failed: ${problems.toString}"
      case Right(fixed)   =>
        val applied = fixed.applied.map(text(_))
        s"autopilot: lint --fix, ${applied.size.toString} repair(s)" +
          (if applied.isEmpty then "" else s": ${applied.mkString("; ")}"))
    private def line(raw: String): QueueItem.Text = QueueItem.Text.lift.carried(carry(raw.take(1000)))
    private def text[A, D](value: A)(using source: Newtype.Lift[A, String, D]): String = unwrap(lift.carried(value))

  private object Numbers extends Newtype[Long, Pure]:
    private[Housekeeping] def shown[A, D](value: A)(using source: Newtype.Lift[A, Long, D]): String =
      unwrap(lift.carried(value)).toString

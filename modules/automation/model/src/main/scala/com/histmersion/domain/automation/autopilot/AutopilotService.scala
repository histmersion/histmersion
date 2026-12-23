package com.histmersion
package domain.automation.autopilot

import domain.automation.managers.Manager
import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.problem.Problems
import kernel.Newtype
import util.database.SharedState

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, Instant}
import java.time.temporal.ChronoUnit

trait AutopilotService:
  def current: Either[Problems, AutopilotService.Record]
  def switched(
      to: AutopilotService.Mode,
      paused: Vector[Manager.Id],
      by: AutopilotService.By
  ): Either[Problems, AutopilotService.Record]
  def settled(queued: AutoDecisions.Count, running: AutoDecisions.Count): Either[Problems, AutopilotService.Record]
  def stamped(cadence: AutopilotService.Cadence): Either[Problems, AutopilotService.Record]

object AutopilotService:
  type By = By.T
  object By extends Newtype[String, Pure]

  type At = At.T
  object At extends Newtype[Instant, Pure]:
    def now(clock: Clock): At = carry(clock.instant().truncatedTo(ChronoUnit.MICROS))

  enum Switch derives CanEqual:
    case On, Off

  enum Mode derives CanEqual:
    case Working, Finish, Pause

  enum Cadence derives CanEqual:
    case Ensure, Backup, Lint, Digest

  final case class Change(at: At, by: By) derives CanEqual

  final case class Cadences(ensure: Option[At], backup: Option[At], lint: Option[At], digest: Option[At])
      derives CanEqual

  object Cadences:
    def none: Cadences = Cadences(ensure = None, backup = None, lint = None, digest = None)

  final case class Record(
      switch: Switch,
      changed: Option[Change],
      paused: Vector[Manager.Id],
      drain: Option[Change],
      drained: Option[At],
      cadences: Cadences
  ) derives CanEqual:
    def mode: Mode =
      if switch == Switch.Off then Mode.Pause else if drain.nonEmpty then Mode.Finish else Mode.Working

    def drainage: AutoDecisions.Drainage =
      if drain.isEmpty then AutoDecisions.Drainage.Working
      else if drained.nonEmpty then AutoDecisions.Drainage.Drained
      else AutoDecisions.Drainage.Draining

  object Record:
    def off: Record =
      Record(Switch.Off, changed = None, Vector.empty, drain = None, drained = None, Cadences.none)

    def switched(record: Record, to: Mode, paused: Vector[Manager.Id], change: Change): Record =
      val changed = record.modify(_.changed).setTo(Some(change))
      to match
        case Mode.Working =>
          changed
            .modify(_.switch)
            .setTo(Switch.On)
            .modify(_.paused)
            .setTo(Vector.empty)
            .modify(_.drain)
            .setTo(None)
            .modify(_.drained)
            .setTo(None)
        case Mode.Finish =>
          changed
            .modify(_.switch)
            .setTo(Switch.On)
            .modify(_.paused)
            .setTo(Vector.empty)
            .modify(_.drain)
            .setTo(record.drain.orElse(Some(change)))
        case Mode.Pause =>
          changed.modify(_.switch).setTo(Switch.Off).modify(_.paused).setTo((record.paused ++ paused).distinct)

    def settled(record: Record, queued: AutoDecisions.Count, running: AutoDecisions.Count, at: At): Record =
      val after = AutoDecisions.Drainage.after(record.drainage, queued = queued, running = running)
      if after == AutoDecisions.Drainage.Drained && record.drained.isEmpty then record.modify(_.drained).setTo(Some(at))
      else record

    def stamped(record: Record, cadence: Cadence, at: At): Record = cadence match
      case Cadence.Ensure => record.modify(_.cadences.ensure).setTo(Some(at))
      case Cadence.Backup => record.modify(_.cadences.backup).setTo(Some(at))
      case Cadence.Lint   => record.modify(_.cadences.lint).setTo(Some(at))
      case Cadence.Digest => record.modify(_.cadences.digest).setTo(Some(at))

  trait Repository:
    def read(using ReadTx): Either[Problems, Option[Record]]
    def write(record: Record)(using WriteTx): Either[Problems, Unit]

  def apply(transactor: Transactor, repository: Repository, clock: Clock): AutopilotService =
    Implementation(transactor, repository, clock)

  final private class Implementation(transactor: Transactor, repository: Repository, clock: Clock)
      extends AutopilotService:
    def current: Either[Problems, Record] = transactor.read(repository.read.map(_.getOrElse(Record.off)))
    def switched(to: Mode, paused: Vector[Manager.Id], by: By): Either[Problems, Record] =
      changed(Record.switched(_, to, paused, Change(At.now(clock), by)))
    def settled(queued: AutoDecisions.Count, running: AutoDecisions.Count): Either[Problems, Record] =
      changed(Record.settled(_, queued = queued, running = running, At.now(clock)))
    def stamped(cadence: Cadence): Either[Problems, Record] =
      changed(Record.stamped(_, cadence, At.now(clock)))

    private def changed(change: Record -> Record): Either[Problems, Record] =
      transactor.write(
        repository.read.flatMap { found =>
          val before = found.getOrElse(Record.off)
          val after = change(before)
          if found.nonEmpty && after == before then Right(before) else repository.write(after).map(_ => after)
        }
      )

  final class InMemory(shared: SharedState[Record], clock: Clock) extends AutopilotService:
    def current: Either[Problems, Record] = Right(shared.get())
    def switched(to: Mode, paused: Vector[Manager.Id], by: By): Either[Problems, Record] =
      changed(Record.switched(_, to, paused, Change(At.now(clock), by)))
    def settled(queued: AutoDecisions.Count, running: AutoDecisions.Count): Either[Problems, Record] =
      changed(Record.settled(_, queued = queued, running = running, At.now(clock)))
    def stamped(cadence: Cadence): Either[Problems, Record] =
      changed(Record.stamped(_, cadence, At.now(clock)))

    private def changed(change: Record -> Record): Either[Problems, Record] =
      shared.atomically(Right(shared.updateAndGet(change)))

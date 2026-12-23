package com.histmersion
package domain.automation.autopilot

import domain.automation.managers.Supervisor
import domain.automation.workflows.Housework
import domain.kernel.problem.Problems

import java.time.Clock

final class Housekeeper(
    autopilot: AutopilotService,
    entries: Vector[Housework],
    busy: Housework.Busy^,
    clock: Clock
) extends Supervisor.Chores:
  def round: Either[Problems, Vector[Housekeeper.Turn]] =
    autopilot.current.map(record =>
      entries.foldLeft(Vector.empty[Housekeeper.Turn])((turns, entry) => turns ++ turn(record, entry).toVector)
    )

  private def turn(record: AutopilotService.Record, entry: Housework): Option[Housekeeper.Turn] =
    val facts = Housework.Facts(
      now = AutopilotService.At.now(clock),
      last = Housekeeper.last(record, entry.cadence),
      switch = record.switch,
      drainage = record.drainage,
      quiet = busy.quiet
    )
    entry.due(facts) match
      case Housework.Due.Later      => None
      case Housework.Due.Waits(why) => Some(Housekeeper.Turn.Waited(entry.name, why))
      case Housework.Due.Now        =>
        val started = for
          _ <- entry.cadence match
            case Housework.Cadence.EachTick       => Right(record)
            case Housework.Cadence.Stamped(stamp) => autopilot.stamped(stamp)
          done <- entry.run(facts)
        yield done
        Some(started.fold(Housekeeper.Turn.Failed(entry.name, _), Housekeeper.Turn.Started(entry.name, _)))

object Housekeeper:
  enum Turn derives CanEqual:
    case Waited(name: Housework.Name, why: Housework.Note)
    case Started(name: Housework.Name, done: Housework.Done)
    case Failed(name: Housework.Name, problems: Problems)

  private def last(record: AutopilotService.Record, cadence: Housework.Cadence): Option[AutopilotService.At] =
    cadence match
      case Housework.Cadence.EachTick                                 => None
      case Housework.Cadence.Stamped(AutopilotService.Cadence.Ensure) => record.cadences.ensure
      case Housework.Cadence.Stamped(AutopilotService.Cadence.Backup) => record.cadences.backup
      case Housework.Cadence.Stamped(AutopilotService.Cadence.Lint)   => record.cadences.lint
      case Housework.Cadence.Stamped(AutopilotService.Cadence.Digest) => record.cadences.digest

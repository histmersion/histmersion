package com.histmersion
package util.data.backup

import domain.kernel.problem.{Outcome, Problem, Problems}
import util.database.{DatabaseSettings, Schema}
import util.nonempty.NonEmptyVector
import util.process.{Processes, Run, Tool}
import util.runtime.Live
import util.storage.{Files, Key, Location, Root, StorageProblem}

import java.time.Clock

final class LiveArchives(
    settings: Live[Backup.Settings],
    database: DatabaseSettings,
    search: Vector[Root],
    chunk: Live[Files.Count],
    output: Run.Output,
    grace: Run.Grace,
    excluded: Vector[Schema.Table],
    clock: Clock
) extends Backup.Archives:
  def prepare(now: Backup.Time, keep: Backup.Keep): Either[Problems, Backup.Prepared^] =
    val current = settings.current
    executable(current.tools) match
      case Left(problems) => Left(problems)
      case Right(tool)    =>
        Run.Time.from(current.timeout) match
          case Left(_)     => Left(NonEmptyVector.one(LiveArchives.Refused.Timeout))
          case Right(time) =>
            StoredArchives.postgres(
              Processes.launching(Map(tool -> Run.Limits(time, output, grace))),
              tool,
              database,
              excluded
            ) match
              case Left(problems) => Left(problems)
              case Right(dump)    =>
                Files.mount(Location.Backups, current.directory) match
                  case Left(problems) => Left(problems)
                  case Right(files)   => StoredArchives(files, dump, clock, chunk.current).prepare(now, keep)

  def list(): Either[Problems, Vector[Backup.Info]] =
    existing() match
      case Left(problems) if problems.toVector.forall {
            case StorageProblem.Absent(_, _) => true
            case _                           => false
          } =>
        Right(Vector.empty)
      case Left(problems) => Left(problems)
      case Right(files)   => StoredArchives(files, LiveArchives.noDump, clock, chunk.current).list()

  def download(file: Backup.File): Either[Problems, Backup.Download^] =
    existing() match
      case Left(problems) => Left(problems)
      case Right(files)   => StoredArchives(files, LiveArchives.noDump, clock, chunk.current).download(file)

  private def existing(): Either[Problems, Files] = Files.existing(Location.Backups, settings.current.directory)

  private def executable(configured: Root): Either[Problems, Tool] =
    LiveArchives
      .toolAt(configured, Key("pg_dump"), search)
      .toRight(NonEmptyVector.one(LiveArchives.Refused.ToolMissing))

object LiveArchives:
  private[backup] def toolAt(configured: Root, name: Key, search: Vector[Root]): Option[Tool] =
    configured.specified
      .fold(search)(Vector(_))
      .find(root => Files.existing(Location.Install, root).exists(_.executable(name)))
      .map(root => Tool.lift.carried(root / name))

  enum Refused extends Problem derives CanEqual:
    case ToolMissing, Timeout
    def outcome: Outcome = Outcome.Unavailable

  private def noDump: StoredArchives.Dump = new StoredArchives.Dump:
    def write(reservation: Files.Reservation^): Either[Problems, Unit] =
      val _ = reservation
      throw UnsupportedOperationException("the read-only archive view cannot create a dump")

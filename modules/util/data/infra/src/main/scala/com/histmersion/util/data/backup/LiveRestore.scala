package com.histmersion
package util.data.backup

import domain.kernel.problem.{Outcome, Problem, Problems}
import util.database.DatabaseSettings
import util.nonempty.NonEmptyVector
import util.process.{Processes, Run}
import util.runtime.Live
import util.storage.{Files, Key, Location, Root}

import java.time.Clock

final class LiveRestore(
    settings: Live[Backup.Settings],
    database: DatabaseSettings,
    search: Vector[Root],
    chunk: Live[Files.Count],
    output: Run.Output,
    grace: Run.Grace,
    clock: Clock
) extends Restore.Source:
  def prepare(file: Backup.File): Either[Problems, Restore.Prepared^] =
    val current = settings.current
    LiveArchives.toolAt(current.tools, Key("pg_restore"), search) match
      case None       => Left(NonEmptyVector.one(LiveRestore.Refused.ToolMissing))
      case Some(tool) =>
        Run.Time.from(current.restore.timeout) match
          case Left(_)     => Left(NonEmptyVector.one(LiveRestore.Refused.Timeout))
          case Right(time) =>
            Files.existing(Location.Backups, current.directory) match
              case Left(problems) => Left(problems)
              case Right(files)   =>
                StoredRestore(
                  files,
                  Processes.launching(Map(tool -> Run.Limits(time, output, grace))),
                  tool,
                  database,
                  current.restore.jobs,
                  clock,
                  chunk.current
                ).prepare(file)

object LiveRestore:
  enum Refused extends Problem derives CanEqual:
    case ToolMissing, Timeout
    def outcome: Outcome = Outcome.Unavailable

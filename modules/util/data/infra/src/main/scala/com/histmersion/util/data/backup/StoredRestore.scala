package com.histmersion
package util.data.backup

import domain.kernel.capability.Io
import domain.kernel.problem.Problems
import kernel.boundary.db.JdbcSource
import util.database.{DatabaseSettings, PgTarget}
import util.nonempty.NonEmptyVector
import util.process.{Argument, ExitCode, Processes, ProcessSession, Service, Tool}
import util.storage.{Content, Files}

import java.time.{Clock, Duration}
import java.util.concurrent.atomic.AtomicBoolean

final class StoredRestore(
    files: Files,
    processes: Processes,
    tool: Tool,
    database: DatabaseSettings,
    clock: Clock,
    chunk: Files.Count
) extends Io:
  def prepare(file: Backup.File): Either[Problems, Restore.Prepared^] =
    val key = Backup.File.key(file)
    val inspected = for
      _ <- if files.plain(key) then Right(()) else Left(NonEmptyVector.one(Backup.Refused.Missing(file)))
      header <- files.readRange(key, Files.Offset(0L), Files.Count(5L))
      _ <-
        if header.sameAs(Content.utf8("PGDMP")) then Right(())
        else Left(NonEmptyVector.one(Backup.Refused.InvalidArchive(file)))
      digest <- files.sha256(key, chunk)
      target <- PgTarget.from(database.url)
      _ <- run(Vector(Argument("--list"), Argument.lift.carried(files.path(key))))
    yield (digest, target)
    inspected match
      case Left(problems)          => Left(problems)
      case Right((digest, target)) => Right(StoredRestore.Ready(this, files, file, digest, target, clock, chunk))

  private def run(arguments: Vector[Argument]): Either[Problems, Unit] =
    val environment =
      JdbcSource.environment[Service.Name, Service.Value, DatabaseSettings.Login, DatabaseSettings.Password](
        Service.Name("PGUSER"),
        Service.Name("PGPASSWORD"),
        database.login,
        database.password
      )
    processes.session(tool) {
      summon[ProcessSession].run(arguments, environment).flatMap { ran =>
        if ran.exit == ExitCode(0) then Right(()) else Left(NonEmptyVector.one(Restore.Refused.ToolFailed(ran.exit)))
      }
    }

object StoredRestore:
  final private class Ready(
      restore: StoredRestore,
      files: Files,
      file: Backup.File,
      digest: Files.Digest,
      target: PgTarget.Target,
      clock: Clock,
      chunk: Files.Count
  ) extends Restore.Prepared:
    private val used = AtomicBoolean(false)
    def run(): Either[Problems, Backup.Elapsed] =
      if !used.compareAndSet(false, true) then Left(NonEmptyVector.one(Restore.Refused.Reused))
      else
        val started = clock.instant()
        val key = Backup.File.key(file)
        for
          current <- files.sha256(key, chunk)
          _ <- if current == digest then Right(()) else Left(NonEmptyVector.one(Restore.Refused.Changed(file)))
          _ <- restore.run(
            target.arguments.map(Argument.lift.carried(_)) ++ Vector(
              Argument("--clean"),
              Argument("--if-exists"),
              Argument("--no-owner"),
              Argument("--no-privileges"),
              Argument("--exit-on-error"),
              Argument.lift.carried(files.path(key))
            )
          )
        yield Backup.Elapsed.of(Duration.between(started, clock.instant()))

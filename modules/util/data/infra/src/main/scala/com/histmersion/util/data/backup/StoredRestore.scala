package com.histmersion
package util.data.backup

import domain.kernel.capability.Io
import domain.kernel.problem.Problems
import kernel.Newtype
import kernel.boundary.db.JdbcSource
import util.database.{DatabaseSettings, PgTarget, Replacement, Replacing}
import util.nonempty.NonEmptyVector
import util.process.{Argument, ExitCode, Processes, ProcessSession, Ran, Run, Service, Tool}
import util.storage.{Content, Files}

import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, Duration}
import java.util.concurrent.atomic.AtomicBoolean

final class StoredRestore(
    files: Files,
    processes: Processes,
    tool: Tool,
    database: DatabaseSettings,
    jobs: Restore.Jobs,
    clock: Clock,
    chunk: Files.Count
) extends Io,
      Restore.Source:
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
      replacing <- Replacing.of(database)
      listed <- invoke(Vector(Argument("--list"), Argument.lift.carried(files.path(key))), Run.Capture.Combined)
      _ <-
        if listed.exit == ExitCode(0) then Right(())
        else Left(NonEmptyVector.one(Restore.Refused.ToolFailed(listed.exit)))
    yield (digest, target, replacing, StoredRestore.Line.objects(listed.output))
    inspected match
      case Left(problems)                               => Left(problems)
      case Right((digest, target, replacing, contents)) =>
        Right(StoredRestore.Ready(this, files, file, digest, target, replacing, contents, clock, chunk))

  private def loaded(target: PgTarget.Target, archive: Argument): Either[Problems, Restore.Diagnosis] =
    invoke(
      target.arguments.map(Argument.lift.carried(_)) ++ Vector(
        Argument("--no-owner"),
        Argument("--no-privileges"),
        Argument("--jobs"),
        StoredRestore.Line.jobs(jobs),
        archive
      ),
      Run.Capture.Diagnostics
    ).flatMap { ran =>
      val diagnosis = Restore.Warning.diagnosed(ran.exit, StoredRestore.Line.lines(ran.output))
      if diagnosis.harmful.isEmpty then Right(diagnosis)
      else Left(NonEmptyVector.one(Restore.Refused.Failed(ran.exit, diagnosis.harmful)))
    }

  private def invoke(arguments: Vector[Argument], capture: Run.Capture): Either[Problems, Ran] =
    val environment =
      JdbcSource.environment[Service.Name, Service.Value, DatabaseSettings.Login, DatabaseSettings.Password](
        Service.Name("PGUSER"),
        Service.Name("PGPASSWORD"),
        database.login,
        database.password
      )
    processes.session(tool) {
      summon[ProcessSession].run(arguments, environment, capture)
    }

object StoredRestore:
  private object Line extends Newtype[String, Pure]:
    def lines(output: Content): Vector[Restore.Warning] =
      output.text.linesIterator.map(line => Restore.Warning.lift.carried(carry(line))).toVector
    def objects(output: Content): Replacement.Objects =
      Replacement.Objects.listed(Replacement.Toc.lift.carried(carry(output.text)))
    def jobs(count: Restore.Jobs): Argument = Argument.lift.carried(carry(Restore.Jobs.count(count).toString))

  final private class Ready(
      engine: StoredRestore,
      files: Files,
      file: Backup.File,
      digest: Files.Digest,
      target: PgTarget.Target,
      replacing: Replacing,
      contents: Replacement.Objects,
      clock: Clock,
      chunk: Files.Count
  ) extends Restore.Prepared:
    private val used = AtomicBoolean(false)
    def run(): Either[Problems, Backup.Elapsed] =
      restore().map(_.duration)
    override def restore(): Either[Problems, Restore.Completed] =
      if !used.compareAndSet(false, true) then Left(NonEmptyVector.one(Restore.Refused.Reused))
      else
        val started = clock.instant()
        val key = Backup.File.key(file)
        for
          current <- files.sha256(key, chunk)
          _ <- if current == digest then Right(()) else Left(NonEmptyVector.one(Restore.Refused.Changed(file)))
          _ <- replacing.created()
          diagnosis <- discardedOnFailure(
            for
              diagnosis <- engine.loaded(target.on(replacing.names.scratch), Argument.lift.carried(files.path(key)))
              _ <- replacing.checked(contents)
              _ <- replacing.swapped()
            yield diagnosis
          )
        yield Restore.Completed(
          duration = Backup.Elapsed.of(Duration.between(started, clock.instant())),
          warnings = diagnosis.harmless,
          replaced = Some(replacing.names.replaced)
        )

    private def discardedOnFailure[A](attempt: Either[Problems, A]): Either[Problems, A] =
      attempt match
        case Right(value)   => Right(value)
        case Left(problems) => Left(replacing.discarded().fold(problems.concat, _ => problems))

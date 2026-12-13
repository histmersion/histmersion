package com.histmersion
package util.data.backup

import domain.kernel.capability.Io
import domain.kernel.problem.{Fault, Outcome, Problem, Problems}
import kernel.boundary.db.JdbcSource
import kernel.boundary.faults.Faults
import util.database.{DatabaseSettings, PgTarget, Schema}
import util.nonempty.NonEmptyVector
import util.process.{Argument, ExitCode, Processes, ProcessSession, Service, Tool}
import util.storage.{Content, Files, Key}

import java.time.{Clock, Duration}

import scala.annotation.tailrec

final class StoredArchives(files: Files, dump: StoredArchives.Dump, clock: Clock, chunk: Files.Count)
    extends Backup.Archives:
  def download(file: Backup.File): Either[Problems, Backup.Download^] =
    files.chunks(Backup.File.key(file), chunk) match
      case Left(problems) => Left(problems)
      case Right(parts)   => Right(StoredArchives.Download(parts))
  def list(): Either[Problems, Vector[Backup.Info]] =
    files.list(Key.Root).flatMap { keys =>
      keys
        .foldLeft[Either[Problems, Vector[Backup.Info]]](Right(Vector.empty)) { (found, key) =>
          Backup.File.fromKey(key) match
            case None                         => found
            case Some(_) if !files.plain(key) => found
            case Some(file)                   =>
              for
                earlier <- found
                stat <- files.stat(key)
                info <- stat match
                  case None        => Right(Vector.empty)
                  case Some(value) =>
                    Backup.Bytes.lift
                      .parsed(value.size)
                      .left
                      .map(_ => NonEmptyVector.one(Backup.Refused.InvalidArchive(file)))
                      .map { bytes =>
                        Vector(
                          Backup.Info(
                            file,
                            bytes,
                            Backup.File.taken(file, Backup.Time.at(Files.Modified.instant(value.modified)))
                          )
                        )
                      }
              yield earlier ++ info
        }
        .map(Backup.Info.newest)
    }

  @tailrec private def fresh(now: Backup.Time, sequence: Backup.Sequence): Backup.File =
    val file = Backup.File.at(now, sequence)
    if files.exists(Backup.File.key(file)) || files.exists(Backup.File.pending(file)) then
      fresh(
        now,
        Backup.Sequence.next(sequence).fold(refusal => throw IllegalStateException(refusal.toString), identity)
      )
    else file

  def prepare(now: Backup.Time, keep: Backup.Keep): Either[Problems, Backup.Prepared^] =
    Right(StoredArchives.Ready(this, fresh(now, Backup.Sequence.first), keep, clock))

  private[backup] def createFile(file: Backup.File, keep: Backup.Keep): Either[Problems, Backup.Result] =
    val key = Backup.File.key(file)
    val started = clock.instant()
    for
      result <- files.reserve(key = key, pending = Backup.File.pending(file)) {
        val reserved = summon[Files.Reservation]
        for
          _ <- dump.write(reserved)
          header <- files.readRange(Backup.File.pending(file), Files.Offset(0L), Files.Count(5L))
          _ <-
            if header.sameAs(Content.utf8("PGDMP")) then Right(())
            else Left(NonEmptyVector.one(Backup.Refused.InvalidArchive(file)))
          hash <- files.sha256(Backup.File.pending(file), chunk)
          digest <- Backup.Digest.lift
            .parsed(hash)
            .left
            .map(_ => NonEmptyVector.one(Backup.Refused.InvalidArchive(file)))
          size <- files.stat(Backup.File.pending(file))
          bytes <- size
            .toRight(NonEmptyVector.one(Backup.Refused.Missing(file)))
            .flatMap(value =>
              Backup.Bytes.lift
                .parsed(value.size)
                .left
                .map(_ => NonEmptyVector.one(Backup.Refused.InvalidArchive(file)))
            )
          _ <- reserved.publish()
        yield (bytes, digest)
      }
      pruning = prune(file, keep)
    yield Backup.Result(
      file,
      result._1,
      result._2,
      Backup.Elapsed.of(Duration.between(started, clock.instant())),
      pruning.files,
      pruning.problems
    )

  private def prune(keeping: Backup.File, keep: Backup.Keep): StoredArchives.Pruning = list() match
    case Left(problems) => StoredArchives.Pruning(Vector.empty, Vector(problems))
    case Right(known)   =>
      @tailrec def loop(
          remaining: List[Backup.File],
          removed: List[Backup.File],
          failed: List[Problems]
      ): StoredArchives.Pruning = remaining match
        case Nil         => StoredArchives.Pruning(removed.reverse.toVector, failed.reverse.toVector)
        case old :: tail =>
          files.delete(Backup.File.key(old)) match
            case Left(problems) => loop(remaining = tail, removed = removed, failed = problems :: failed)
            case Right(_)       => loop(remaining = tail, removed = old :: removed, failed = failed)
      loop(
        remaining = Backup.Keep.prune(known.map(_.file), keep).filterNot(_ == keeping).toList,
        removed = Nil,
        failed = Nil
      )

object StoredArchives:
  final private[backup] case class Pruning(files: Vector[Backup.File], problems: Vector[Problems])
  final private class Ready(archives: StoredArchives, val file: Backup.File, keep: Backup.Keep, clock: Clock)
      extends Backup.Prepared:
    private val started = clock.instant()
    def elapsed: Backup.Elapsed = Backup.Elapsed.of(Duration.between(started, clock.instant()))
    def run(): Either[Problems, Backup.Result] =
      try archives.createFile(file, keep)
      catch case Faults.Caught(fault) => Left(NonEmptyVector.one(Crashed(fault)))
  final private class Download(parts: Files.Chunks) extends Backup.Download:
    def next(): Either[Problems, Option[Vector[Byte]]] = parts.next().map(_.map(_.toBytes.toVector))
  trait Dump extends Io:
    def write(reservation: Files.Reservation^): Either[Problems, Unit]

  def postgres(
      processes: Processes,
      tool: Tool,
      settings: DatabaseSettings,
      excluded: Vector[Schema.Table]
  ): Either[Problems, Dump^] =
    PgTarget.from(settings.url) match
      case Left(problems) => Left(problems)
      case Right(target)  => Right(PostgresDump(processes, tool, settings, excluded, target))

  final private class PostgresDump(
      processes: Processes,
      tool: Tool,
      settings: DatabaseSettings,
      excluded: Vector[Schema.Table],
      target: PgTarget.Target
  ) extends Dump:
    def write(reservation: Files.Reservation^): Either[Problems, Unit] =
      val environment =
        JdbcSource.environment[Service.Name, Service.Value, DatabaseSettings.Login, DatabaseSettings.Password](
          Service.Name("PGUSER"),
          Service.Name("PGPASSWORD"),
          settings.login,
          settings.password
        )
      val arguments = target.arguments.map(Argument.lift.carried(_)) ++
        excluded.map(table => Argument.lift.carried(Schema.Table.excludedRows(table))) ++
        Vector(Argument("-Fc"), Argument("-f"), Argument.lift.carried(reservation.path))
      processes.session(tool) {
        summon[ProcessSession].run(arguments, environment).flatMap { ran =>
          if ran.exit == ExitCode(0) then Right(())
          else Left(NonEmptyVector.one(StoredArchives.Failed(tool, ran.exit)))
        }
      }

  final case class Failed(tool: Tool, exit: ExitCode) extends Problem:
    def outcome: Outcome = Outcome.Unavailable

  final case class Crashed(fault: Fault) extends Problem:
    def outcome: Outcome = Outcome.Fault

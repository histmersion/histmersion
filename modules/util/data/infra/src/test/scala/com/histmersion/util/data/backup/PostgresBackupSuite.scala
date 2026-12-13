package com.histmersion
package util.data.backup

import domain.kernel.problem.Problems
import util.database.{Instance, Schema, TestDatabase}
import util.nonempty.NonEmptyVector
import util.process.{Argument, ExitCode, Processes, ProcessProblem, ProcessSession, Run, Tool}
import util.storage.{Content, Files, Key, Location}

import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class PostgresBackupSuite extends FunSuite:
  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-13T10:11:12Z"), ZoneOffset.UTC)
  private def limits: Run.Limits = Run.Limits(Run.Time(60000L), Run.Output(1048576), Run.Grace(1000L))

  test("a real process timeout removes its partial dump and never prunes the prior backup"):
    Files
      .temporary(Location.Backups) {
        val files = summon[Files]
        val prior = Key("histmersion-20261212T101112Z.dump")
        assertEquals(files.write(prior, Content.utf8("PGDMP prior archive")), Right(()))
        val processes =
          Processes.launching(Map(Tool("sh") -> Run.Limits(Run.Time(200L), Run.Output(1024), Run.Grace(200L))))
        val dump = new StoredArchives.Dump:
          def write(reservation: Files.Reservation^): Either[Problems, Unit] =
            processes.session(Tool("sh")) {
              summon[ProcessSession]
                .run(
                  Vector(
                    Argument("-c"),
                    Argument("printf PGDMP > \"$1\"; while :; do :; done"),
                    Argument("backup-timeout"),
                    Argument.lift.carried(reservation.path)
                  )
                )
                .flatMap(ran =>
                  if ran.exit == ExitCode(0) then Right(())
                  else Left(NonEmptyVector.one(StoredArchives.Failed(Tool("sh"), ran.exit)))
                )
            }
        val result =
          StoredArchives(files, dump, clock, Files.Count(65536L)).create(Backup.Time.now(clock), Backup.Keep(1))
        result.left.toOption.map(_.head) match
          case Some(ProcessProblem.TimedOut(tool, time)) =>
            assertEquals(tool, Tool("sh"))
            assertEquals(time, Run.Time(200L))
          case other => fail(other.toString)
        assertEquals(files.list(Key.Root), Right(Vector(prior)))
        assertEquals(files.read(prior).map(_.text), Right("PGDMP prior archive"))
      }
      .fold(problems => fail(problems.toString), identity)

  test("a real custom-format pg_dump has a readable directory, exact size and SHA-256"):
    TestDatabase.scratch("m8_backup") { settings =>
      TestDatabase.opened(settings, Instance.Holder("m8-backup")) { database =>
        assert(database.migrate().isRight)
        Files
          .temporary(Location.Backups) {
            val files = summon[Files]
            val processes = Processes.launching(Map(Tool("pg_dump") -> limits, Tool("pg_restore") -> limits))
            val dump = StoredArchives
              .postgres(
                processes,
                Tool("pg_dump"),
                settings,
                Vector(Schema.Table("log_events"), Schema.Table("log_writes"), Schema.Table("log_counts"))
              )
              .fold(problems => fail(problems.toString), identity)
            val archives = StoredArchives(files, dump, clock, Files.Count(65536L))
            val result = archives
              .create(Backup.Time.now(clock), Backup.Keep(2))
              .fold(problems => fail(problems.toString), identity)
            val key = Backup.File.key(result.file)
            assertEquals(files.readRange(key, Files.Offset(0L), Files.Count(5L)).map(_.text), Right("PGDMP"))
            assertEquals(
              files.stat(key).map(_.map(stat => Backup.Bytes.lift.parsed(stat.size))),
              Right(Some(Right(result.bytes)))
            )
            assertEquals(
              files.sha256(key, Files.Count(65536L)).map(digest => Backup.Digest.lift.parsed(digest)),
              Right(Right(result.sha256))
            )
            val directory = processes
              .session(Tool("pg_restore")) {
                summon[ProcessSession].run(Vector(Argument("-l"), Argument.lift.carried(files.path(key))))
              }
              .fold(problems => fail(problems.toString), identity)
            assertEquals(directory.exit, ExitCode(0))
            assert(directory.output.text.contains("sources"))
            assert(directory.output.text.contains("TABLE public log_events"))
            assert(!directory.output.text.contains("TABLE DATA public log_events"))
            assert(!directory.output.text.contains("TABLE DATA public log_writes"))
            assert(!directory.output.text.contains("TABLE DATA public log_counts"))
            assertEquals(files.list(Key.Root), Right(Vector(key)))
          }
          .fold(problems => fail(problems.toString), identity)
      }
    }

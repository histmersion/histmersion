package com.histmersion
package util.data.backup

import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector
import util.process.{ExitCode, Tool}
import util.storage.{Content, Files, Key, Location}

import munit.FunSuite

import java.io.IOException
import java.time.{Clock, Instant, ZoneOffset}

final class BackupContractSuite extends FunSuite:
  private enum Twin:
    case Mounted, Memory

  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-13T10:11:12Z"), ZoneOffset.UTC)
  private def now: Backup.Time = Backup.Time.now(clock)
  private def readGrant: Granted.SettingsRead = Granted.SettingsRead(Principal.Local)
  private def writeGrant: Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)

  private def stored[A](twin: Twin)(work: Files^ ?=> A): A = twin match
    case Twin.Memory  => work(using Files.inMemory(Location.Backups))
    case Twin.Mounted => Files.temporary(Location.Backups)(work).fold(problems => fail(problems.toString), identity)

  private def writer: StoredArchives.Dump = new StoredArchives.Dump:
    def write(reservation: Files.Reservation^): Either[Problems, Unit] =
      reservation.write(Content.utf8("PGDMP fixture archive"))

  private def service(twin: Twin, archives: Backup.Archives): BackupService^ = twin match
    case Twin.Mounted => BackupService(archives)
    case Twin.Memory  => BackupService.InMemory(archives)

  Twin.values.foreach { twin =>
    test(s"${twin.toString}: admission is exclusive and each prepared backup runs once"):
      stored(twin) {
        val files = summon[Files]
        val backups = service(twin, StoredArchives(files, writer, clock, Files.Count(8L)))
        val prepared =
          backups.prepare(now, Backup.Keep(0))(using writeGrant).fold(problems => fail(problems.toString), identity)
        backups.status()(using readGrant) match
          case Some(Backup.Status.Running(file, since)) =>
            assertEquals(file, prepared.file)
            assertEquals(since, now)
          case other => fail(other.toString)
        assert(backups.prepare(now, Backup.Keep(0))(using writeGrant).isLeft)
        assert(prepared.run().isRight)
        assert(prepared.run().isLeft)
        assertEquals(files.list(Key.Root), Right(Vector(Backup.File.key(prepared.file))))
        assert(backups.create(now, Backup.Keep(0))(using writeGrant).isRight)
      }

    test(s"${twin.toString}: same-second creation, digest, listing, pruning and status share one contract"):
      stored(twin) {
        val files = summon[Files]
        val archives = StoredArchives(files, writer, clock, Files.Count(8L))
        val backups = service(twin, archives)
        assertEquals(backups.status()(using readGrant), None)
        val results = Vector.fill(3)(
          backups.create(now, Backup.Keep(2))(using writeGrant).fold(problems => fail(problems.toString), identity)
        )
        assertEquals(results.map(_.file).distinct.size, 3)
        assertEquals(results.head.pruned, Vector.empty)
        assertEquals(results(1).pruned, Vector.empty)
        assertEquals(results(2).pruned, Vector(results.head.file))
        val listing = backups.list()(using readGrant).fold(problems => fail(problems.toString), identity)
        assertEquals(listing.map(_.file), results.drop(1).reverse.map(_.file))
        results.drop(1).foreach { result =>
          val key = Backup.File.key(result.file)
          assertEquals(files.read(key).map(_.text), Right("PGDMP fixture archive"))
          assertEquals(
            files
              .sha256(key, Files.Count(8L))
              .flatMap(digest =>
                Backup.Digest.lift
                  .parsed(digest)
                  .left
                  .map(_ => NonEmptyVector.one(Backup.Refused.InvalidArchive(result.file)))
              ),
            Right(result.sha256)
          )
          assertEquals(result.bytes, Backup.Bytes(21L))
          val download =
            backups.download(result.file)(using readGrant).fold(problems => fail(problems.toString), identity)
          var received = Vector.empty[Byte]
          var complete = false
          while !complete do
            download.next().fold(problems => fail(problems.toString), identity) match
              case None        => complete = true
              case Some(bytes) =>
                assert(bytes.size <= 8)
                received ++= bytes
          assertEquals(Content.ofVector(received).text, "PGDMP fixture archive")
        }
        backups.status()(using readGrant) match
          case Some(Backup.Status.Done(result)) => assertEquals(result, results.last)
          case other                            => fail(other.toString)
      }

    test(s"${twin.toString}: failed and malformed dumps remove staging and preserve every existing archive"):
      stored(twin) {
        val files = summon[Files]
        val existing = Backup.File.at(now, Backup.Sequence.first)
        assertEquals(
          StoredArchives(files, writer, clock, Files.Count(8L)).create(now, Backup.Keep(0)).map(_.file),
          Right(existing)
        )
        val failed = new StoredArchives.Dump:
          def write(reservation: Files.Reservation^): Either[Problems, Unit] =
            reservation
              .write(Content.utf8("partial"))
              .flatMap(_ => Left(NonEmptyVector.one(StoredArchives.Failed(Tool("pg_dump"), ExitCode(1)))))
        val backups = service(twin, StoredArchives(files, failed, clock, Files.Count(8L)))
        assert(backups.create(now, Backup.Keep(1))(using writeGrant).isLeft)
        assertEquals(files.list(Key.Root), Right(Vector(Backup.File.key(existing))))
        backups.status()(using readGrant) match
          case Some(Backup.Status.Failed(_, _, _)) => ()
          case other                               => fail(other.toString)
        val malformed = new StoredArchives.Dump:
          def write(reservation: Files.Reservation^): Either[Problems, Unit] =
            reservation.write(Content.utf8("wrong archive"))
        assert(StoredArchives(files, malformed, clock, Files.Count(8L)).create(now, Backup.Keep(1)).isLeft)
        assertEquals(files.list(Key.Root), Right(Vector(Backup.File.key(existing))))
        val crashed = new StoredArchives.Dump:
          def write(reservation: Files.Reservation^): Either[Problems, Unit] =
            val _ = reservation
            throw IOException("fixture dump fault")
        val interrupted = service(twin, StoredArchives(files, crashed, clock, Files.Count(8L)))
        assert(interrupted.create(now, Backup.Keep(1))(using writeGrant).isLeft)
        interrupted.status()(using readGrant) match
          case Some(Backup.Status.Failed(_, _, _)) => ()
          case other                               => fail(other.toString)
        assertEquals(files.list(Key.Root), Right(Vector(Backup.File.key(existing))))
      }
  }

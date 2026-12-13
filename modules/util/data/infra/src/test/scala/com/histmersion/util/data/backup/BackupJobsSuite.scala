package com.histmersion
package util.data.backup

import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector
import util.runtime.{Scope, Signal}
import util.storage.{Content, Files, Key, Location}

import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}

final class BackupJobsSuite extends FunSuite:
  private enum Twin:
    case Mounted, Memory

  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-13T10:11:12Z"), ZoneOffset.UTC)
  private def readGrant: Granted.SettingsRead = Granted.SettingsRead(Principal.Local)
  private def writeGrant: Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)

  private def stored[A](twin: Twin)(work: Files^ ?=> A): A = twin match
    case Twin.Memory  => work(using Files.inMemory(Location.Backups))
    case Twin.Mounted => Files.temporary(Location.Backups)(work).fold(problems => fail(problems.toString), identity)

  private def service(twin: Twin, archives: Backup.Archives): BackupService^ = twin match
    case Twin.Mounted => BackupService(archives)
    case Twin.Memory  => BackupService.InMemory(archives)

  Twin.values.foreach { twin =>
    test(s"${twin.toString}: request waiting expires; another request joins the same background backup"):
      stored(twin) {
        val entered = Signal[Unit]()
        val proceed = Signal[Unit]()
        val dump = new StoredArchives.Dump:
          def write(reservation: Files.Reservation^): Either[Problems, Unit] =
            entered.complete(())
            proceed.await(Duration.ofSeconds(5L)) match
              case None    => Left(NonEmptyVector.one(Backup.Refused.Interrupted))
              case Some(_) => reservation.write(Content.utf8("PGDMP background fixture"))
        val files = summon[Files]
        val backups = service(twin, StoredArchives(files, dump, clock, Files.Count(8L)))
        val jobs = BackupJobs(backups, clock)
        assertEquals(jobs.status()(using readGrant), None)
        Scope.supervisedWith(jobs) {
          val _ = Scope.fork(jobs.run())
          val first = jobs.start(Backup.Time.now(clock), Backup.Keep(2), Duration.ZERO)(using writeGrant)
          assert(entered.await(Duration.ofSeconds(5L)).nonEmpty)
          val again = jobs.start(Backup.Time.now(clock), Backup.Keep(2), Duration.ZERO)(using writeGrant)
          (first, again) match
            case (Right(Backup.Status.Running(file, _)), Right(Backup.Status.Running(same, _))) =>
              assertEquals(same, file)
            case other => fail(other.toString)
          proceed.complete(())
          jobs.start(Backup.Time.now(clock), Backup.Keep(2), Duration.ofSeconds(5L))(using writeGrant) match
            case Right(Backup.Status.Done(result)) =>
              assertEquals(jobs.status()(using readGrant).map(_.toString), Some(Backup.Status.Done(result).toString))
            case other => fail(other.toString)
        }
        jobs.status()(using readGrant) match
          case Some(Backup.Status.Done(result)) =>
            assertEquals(files.read(Backup.File.key(result.file)).map(_.text), Right("PGDMP background fixture"))
          case other => fail(other.toString)
      }

    test(s"${twin.toString}: cancellation completes both status views and removes the partial archive"):
      stored(twin) {
        val entered = Signal[Unit]()
        val never = Signal[Unit]()
        val dump = new StoredArchives.Dump:
          def write(reservation: Files.Reservation^): Either[Problems, Unit] =
            reservation.write(Content.utf8("PGDMP partial")).flatMap { _ =>
              entered.complete(())
              val _ = never.await(Duration.ofSeconds(30L))
              Left(NonEmptyVector.one(Backup.Refused.Interrupted))
            }
        val files = summon[Files]
        val backups = service(twin, StoredArchives(files, dump, clock, Files.Count(8L)))
        val jobs = BackupJobs(backups, clock)
        Scope.supervisedWith(jobs) {
          val _ = Scope.fork(jobs.run())
          assert(jobs.start(Backup.Time.now(clock), Backup.Keep(2), Duration.ZERO)(using writeGrant).isRight)
          assert(entered.await(Duration.ofSeconds(5L)).nonEmpty)
        }
        jobs.status()(using readGrant) match
          case Some(Backup.Status.Failed(_, _, _)) => ()
          case other                               => fail(other.toString)
        backups.status()(using readGrant) match
          case Some(Backup.Status.Failed(_, _, _)) => ()
          case other                               => fail(other.toString)
        assertEquals(files.list(Key.Root), Right(Vector.empty))
      }
  }

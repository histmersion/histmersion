package com.histmersion
package util.data.backup

import util.database.TestDatabase
import util.process.Run
import util.runtime.Live
import util.storage.{Content, Files, Key, Location, Root}

import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}
import java.util.concurrent.atomic.AtomicReference

final class LiveArchivesSuite extends FunSuite:
  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-13T10:11:12Z"), ZoneOffset.UTC)

  private def settings(directory: Root, tools: Root): Backup.Settings = Backup.Settings(
    directory = directory,
    tools = tools,
    timeout = Duration.ofSeconds(30L),
    waitForRequest = Duration.ZERO,
    keep = Backup.Keep(2),
    drain = Duration.ofSeconds(1L),
    restore = Restore.Settings(timeout = Duration.ofSeconds(30L), jobs = Restore.Jobs(1))
  )

  test(
    "listing and refused preparation create no directory; reload redirects new reads without changing an open download"
  ):
    TestDatabase.scratch("m8_backup_reload") { database =>
      Files
        .temporary(Location.Backups) {
          val parent = summon[Files]
          val first = parent.path(Key("first"))
          val second = parent.path(Key("second"))
          val tools = parent.path(Key("absent-tools"))
          val configuration = AtomicReference(settings(directory = first, tools = tools))
          val live = new Live[Backup.Settings]:
            def current: Backup.Settings = configuration.get()
          val archives = LiveArchives(
            live,
            database,
            Vector.empty,
            Live.fixed(Files.Count(8L)),
            Run.Output(1024),
            Run.Grace(0L),
            Vector.empty,
            clock
          )
          assertEquals(archives.list(), Right(Vector.empty))
          assert(!parent.exists(Key("first")))
          assertEquals(
            archives.prepare(Backup.Time.now(clock), Backup.Keep(2)).left.toOption.map(_.head),
            Some(LiveArchives.Refused.ToolMissing)
          )
          assert(!parent.exists(Key("first")))
          val name = Key("histmersion-20261213T101112Z.dump")
          val firstFiles = Files.mount(Location.Backups, first).fold(problems => fail(problems.toString), identity)
          assertEquals(firstFiles.write(name, Content.utf8("PGDMP first")), Right(()))
          val file = Backup.File.fromKey(name).getOrElse(fail("fixture filename"))
          val opened = archives.download(file).fold(problems => fail(problems.toString), identity)
          val secondFiles = Files.mount(Location.Backups, second).fold(problems => fail(problems.toString), identity)
          assertEquals(secondFiles.write(name, Content.utf8("PGDMP second")), Right(()))
          configuration.set(settings(directory = second, tools = tools))
          assertEquals(archives.list().map(_.map(_.bytes)), Right(Vector(Backup.Bytes(12L))))
          assertEquals(opened.next().map(_.map(Content.ofVector(_).text)), Right(Some("PGDMP fi")))
          val redirected = archives.download(file).fold(problems => fail(problems.toString), identity)
          assertEquals(redirected.next().map(_.map(Content.ofVector(_).text)), Right(Some("PGDMP se")))
        }
        .fold(problems => fail(problems.toString), identity)
    }

package com.histmersion
package util.data.backup

import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class BackupSuite extends FunSuite:
  private def at(text: String): Backup.Time = Backup.Time.now(Clock.fixed(Instant.parse(text), ZoneOffset.UTC))
  private def file(text: String): Backup.File =
    Backup.File.from(Backup.Raw.of(text)).fold(refused => fail(refused.toString), identity)

  test("filenames reject traversal, options, separators, empty and oversized input"):
    Vector("", "../foreign.dump", "a/b.dump", "a\\b.dump", "-f.dump", ".dump", "a" * 124 + ".dump", "file.dump.part")
      .foreach { raw =>
        assert(Backup.File.from(Backup.Raw.of(raw)).isLeft, raw)
      }
    assertEquals(file(" own.dump "), file("own.dump"))

  test("names use UTC and resolve same-second collisions numerically"):
    val time = at("2026-12-13T10:11:12.999999Z")
    val first = Backup.Sequence.first
    val next = Backup.Sequence.next(first).fold(refused => fail(refused.toString), identity)
    assertEquals(Backup.File.at(time, first), file("histmersion-20261213T101112Z.dump"))
    assertEquals(Backup.File.at(time, next), file("histmersion-20261213T101112Z-2.dump"))
    assert(Backup.Sequence.next(Backup.Sequence(2147483647)).isLeft)

  test("retention leaves foreign archives alone and keeps numeric newest, with zero retaining all"):
    val files = Vector(
      file("own.dump"),
      file("histmersion-20261213T101112Z-10.dump"),
      file("histmersion-20261213T101112Z.dump"),
      file("histmersion-20261213T101112Z-2.dump")
    )
    assertEquals(Backup.Keep.prune(files, Backup.Keep(2)), Vector(files(2)))
    assertEquals(Backup.Keep.prune(files.reverse, Backup.Keep(2)), Vector(files(2)))
    assertEquals(Backup.Keep.prune(files, Backup.Keep(0)), Vector.empty)
    assertEquals(Backup.File.written(file("histmersion-20261313T101112Z.dump")), None)

  test("a pinned backup is never pruned and keeps the time of its name"):
    val old = file("histmersion-20201213T101112Z.dump")
    val pinned = Backup.File.pinned(old).fold(refused => fail(refused.toString), identity)
    assertEquals(pinned, file("pinned-histmersion-20201213T101112Z.dump"))
    assertEquals(Backup.File.pinned(pinned), Right(pinned))
    val newer = Vector(
      file("histmersion-20261213T101112Z.dump"),
      file("histmersion-20261214T101112Z.dump"),
      file("histmersion-20261215T101112Z.dump")
    )
    assertEquals(Backup.Keep.prune(pinned +: newer, Backup.Keep(1)), newer.take(2))
    assertEquals(Backup.Keep.prune(pinned +: newer, Backup.Keep(1)).contains(pinned), false)
    assertEquals(Backup.File.taken(pinned, at("2030-01-01T00:00:00Z")), at("2020-12-13T10:11:12Z"))
    assertEquals(Backup.Keep.prune(newer, Backup.Keep.every), Vector.empty)

  test("retention has a unique tie breaker and parses old numeric suffixes without overflow"):
    val files = Vector(
      file("histmersion-20261213T101112Z-02.dump"),
      file("histmersion-20261213T101112Z-2.dump"),
      file("histmersion-20261213T101112Z-99999999999999999999.dump")
    )
    assertEquals(Backup.Keep.prune(files, Backup.Keep(2)), Vector(files.head))
    assertEquals(Backup.Keep.prune(files.reverse, Backup.Keep(2)), Vector(files.head))

  test("listing has a total order even when creation times tie"):
    val time = at("2026-12-13T10:11:12Z")
    val files = Vector(file("z.dump"), file("A.dump"), file("a.dump"))
    val rows = files.map(Backup.Info(_, Backup.Bytes(5L), time))
    assertEquals(Backup.Info.newest(rows).map(_.file), Vector(files(0), files(2), files(1)))
    assertEquals(Backup.Info.newest(rows.reverse), Backup.Info.newest(rows))
    assertEquals(Backup.File.taken(file("histmersion-20261213T101112Z.dump"), at("2030-01-01T00:00:00Z")), time)

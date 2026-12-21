package com.histmersion
package util.storage.inspection

import util.storage.{Files, Key, Location, Root, StorageProblem}

import munit.FunSuite

import java.nio.file.{Files as Disk, Path}
import java.time.{Clock, Instant, ZoneId, ZoneOffset}
import java.util.concurrent.atomic.AtomicLong

final class InspectorSuite extends FunSuite:
  private def generous: Measurement.Limits = Measurement.Limits(Measurement.Entries(1000L), Measurement.Millis(60000L))

  private def opened(root: Path, limits: Measurement.Limits = generous): Inspector =
    Inspector
      .at(Location.Basemap, Root.of(root.toString), limits, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC))
      .getOrElse(fail("no inspector"))

  private def removed(root: Path): Unit =
    val files: Files = Files.existing(Location.Scratch, Root.of(root.toString)).getOrElse(fail("no cleanup root"))
    val deleted = files.delete(Key.Root)
    assertEquals(deleted, Right(()))

  test("a missing root remains missing and uses the nearest existing ancestor's volume"):
    val parent = Disk.createTempDirectory("inspect-missing")
    val absent = parent.resolve("absent").resolve("basemap")
    try
      val inspector = opened(absent)
      val measured = inspector.measure(Key.Root).getOrElse(fail("no missing-root measurement"))
      assertEquals(
        measured,
        Measurement(
          bytes = Measurement.Bytes(0L),
          files = Measurement.Files(0L),
          kind = Measurement.Kind.Missing,
          partial = Measurement.Partial.Whole,
          unreadable = Measurement.Unreadable(0L)
        )
      )
      val volume = inspector.volume.getOrElse(fail("no volume answer")).getOrElse(fail("no volume"))
      assertEquals(volume.id, Measurement.Volume.Id.of(Disk.getFileStore(parent).toString))
      assert(!Disk.exists(parent.resolve("absent")))
    finally removed(parent)

  test("one inspector measures the complete tree and the original archive, unfinished part and cache"):
    val root = Disk.createTempDirectory("inspect-basemap")
    try
      val _ = Disk.write(root.resolve("vector.pmtiles"), Array.fill[Byte](2000)(1))
      val _ = Disk.createDirectories(root.resolve(".terrain.part"))
      val _ = Disk.write(root.resolve(".terrain.part/0001"), Array.fill[Byte](1000)(1))
      val _ = Disk.createDirectories(root.resolve("vector-cache/tiles/3/0"))
      val _ = Disk.write(root.resolve("vector-cache/tiles/3/0/0.mvt"), Array.fill[Byte](3000)(1))
      val inspector = opened(root)
      val total = inspector.measure(Key.Root).getOrElse(fail("no tree measurement"))
      assertEquals(
        (total.bytes, total.files, total.kind, total.partial, total.unreadable),
        (
          Measurement.Bytes(6000L),
          Measurement.Files(3L),
          Measurement.Kind.Directory,
          Measurement.Partial.Whole,
          Measurement.Unreadable(0L)
        )
      )
      assertEquals(inspector.measure(Key("vector.pmtiles")).map(_.bytes), Right(Measurement.Bytes(2000L)))
      assertEquals(inspector.measure(Key(".terrain.part")).map(_.bytes), Right(Measurement.Bytes(1000L)))
      assertEquals(inspector.measure(Key("vector-cache")).map(_.bytes), Right(Measurement.Bytes(3000L)))
    finally removed(root)

  test("a shared inspector reads the injected volume for present and missing roots"):
    val root = Disk.createTempDirectory("inspect-volume")
    try
      val expected = Measurement.Volume(
        Measurement.Volume.Id("fixture-disk"),
        Measurement.Bytes(1000000000000L),
        Measurement.Bytes(100000000000L)
      )
      val budget = Inspector.Budget.started(generous, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC))
      Vector(root, root.resolve("absent")).foreach { path =>
        val inspector: Inspector =
          Inspector.sharing(Location.Basemap, Root.of(path.toString), budget, Inspector.Volumes.fixed(expected)) match
            case Right(opened) => opened
            case Left(_)       => fail("no inspector")
        assertEquals(inspector.volume, Right(Some(expected)))
        assertEquals(inspector.volume, Right(Some(expected)))
      }
      assert(!Disk.exists(root.resolve("absent")))
    finally removed(root)

  test("the entry budget is shared across measurements and partial sizes are lower bounds"):
    val root = Disk.createTempDirectory("inspect-budget")
    try
      val _ = Disk.write(root.resolve("a"), Array.fill[Byte](10)(1))
      val _ = Disk.write(root.resolve("b"), Array.fill[Byte](20)(1))
      val inspector = opened(root, Measurement.Limits(Measurement.Entries(1L), Measurement.Millis(60000L)))
      val first = inspector.measure(Key("a")).getOrElse(fail("no first measurement"))
      val second = inspector.measure(Key("b")).getOrElse(fail("no second measurement"))
      assertEquals(
        (first.bytes, first.files, first.partial),
        (Measurement.Bytes(10L), Measurement.Files(1L), Measurement.Partial.Whole)
      )
      assertEquals(
        (second.bytes, second.files, second.partial),
        (Measurement.Bytes(0L), Measurement.Files(0L), Measurement.Partial.Partial)
      )
      val timed = opened(root, Measurement.Limits(Measurement.Entries(1000L), Measurement.Millis(0L)))
      val expired = timed.measure(Key.Root).getOrElse(fail("no expired measurement"))
      assertEquals(
        (expired.bytes, expired.files, expired.partial),
        (Measurement.Bytes(0L), Measurement.Files(0L), Measurement.Partial.Partial)
      )
    finally removed(root)

  test("walking never follows child symlinks and explicit reads refuse an escaping ancestor"):
    val root = Disk.createTempDirectory("inspect-links")
    val outside = Disk.createTempDirectory("inspect-outside")
    try
      val _ = Disk.write(root.resolve("local"), Array.fill[Byte](10)(1))
      val _ = Disk.write(outside.resolve("secret"), Array.fill[Byte](100)(1))
      val _ = Disk.createSymbolicLink(root.resolve("escape"), outside)
      val _ = Disk.createSymbolicLink(root.resolve("cycle"), root)
      val inspector = opened(root)
      val total = inspector.measure(Key.Root).getOrElse(fail("no symlink-safe measurement"))
      assertEquals((total.bytes, total.files), (Measurement.Bytes(10L), Measurement.Files(1L)))
      assertEquals(
        inspector.measure(Key("escape/secret")).left.toOption.map(_.head),
        Some(StorageProblem.OutsideRoot(Location.Basemap, Key("escape/secret")))
      )
    finally
      removed(root)
      removed(outside)

  test("the injected clock ends the traversal at its configured time budget"):
    val root = Disk.createTempDirectory("inspect-clock")
    try
      val _ = Disk.write(root.resolve("a"), Array.fill[Byte](10)(1))
      val ticks = AtomicLong(0L)
      val clock = new Clock:
        def getZone(): ZoneId = ZoneOffset.UTC
        override def withZone(zone: ZoneId): Clock = Clock.fixed(Instant.EPOCH, zone)
        def instant(): Instant = Instant.EPOCH.plusMillis(ticks.getAndIncrement())
      val limits = Measurement.Limits(Measurement.Entries(1000L), Measurement.Millis(1L))
      val inspector: Inspector = Inspector.at(Location.Basemap, Root.of(root.toString), limits, clock) match
        case Right(opened) => opened
        case Left(_)       => fail("no clock-bound inspector")
      val expired = inspector.measure(Key.Root).getOrElse(fail("no timed measurement"))
      assertEquals(expired.partial, Measurement.Partial.Partial)
      assertEquals(expired.bytes, Measurement.Bytes(0L))
      val fixed = opened(root, limits).measure(Key.Root).getOrElse(fail("no fixed-clock measurement"))
      assertEquals(fixed.partial, Measurement.Partial.Whole)
      assertEquals(fixed.bytes, Measurement.Bytes(10L))
    finally removed(root)

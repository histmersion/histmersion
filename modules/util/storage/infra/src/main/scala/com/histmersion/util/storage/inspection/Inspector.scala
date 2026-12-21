package com.histmersion
package util.storage.inspection

import domain.kernel.capability.Io
import domain.kernel.problem.Problems
import kernel.boundary.faults.Faults
import util.nonempty.NonEmptyVector
import util.storage.{Key, Location, Root, StorageProblem}

import java.io.IOException
import java.nio.file.{Files as Disk, FileVisitResult, LinkOption, Path, SimpleFileVisitor}
import java.nio.file.attribute.BasicFileAttributes
import java.time.{Clock, Duration, Instant}
import java.util.concurrent.atomic.AtomicLong

import scala.annotation.tailrec

final class Inspector private (
    location: Location,
    root: Path,
    budget: Inspector.Budget,
    volumes: Inspector.Volumes
) extends Io:
  private def take(): Boolean = budget.take()

  private def guarded[A](key: Key)(body: => Either[Problems, A]): Either[Problems, A] =
    try body
    catch case Faults.Caught(fault) => Left(NonEmptyVector.one(StorageProblem.Failed(location, key, fault)))

  private def path(key: Key): Either[Problems, Path] =
    val candidate = root.resolve(key.text)
    if Disk.exists(root) && Inspector.nearest(candidate).exists(!_.toRealPath().startsWith(root)) then
      Left(NonEmptyVector.one(StorageProblem.OutsideRoot(location, key)))
    else Right(candidate)

  def volume: Either[Problems, Option[Measurement.Volume]] = guarded(Key.Root):
    Right(volumes.read(Root.of(root.toString)))

  def measure(key: Key): Either[Problems, Measurement] = guarded(key):
    path(key).map { candidate =>
      val kind =
        if !Disk.exists(candidate, LinkOption.NOFOLLOW_LINKS) then Measurement.Kind.Missing
        else if Disk.isRegularFile(candidate, LinkOption.NOFOLLOW_LINKS) then Measurement.Kind.File
        else if Disk.isDirectory(candidate, LinkOption.NOFOLLOW_LINKS) then Measurement.Kind.Directory
        else Measurement.Kind.Other
      var bytes = 0L
      var files = 0L
      var unreadable = 0L
      var partial = Measurement.Partial.Whole
      if kind != Measurement.Kind.Missing then
        val visitor = new SimpleFileVisitor[Path]:
          private def admitted(): FileVisitResult =
            if take() then FileVisitResult.CONTINUE
            else
              partial = Measurement.Partial.Partial
              FileVisitResult.TERMINATE

          override def preVisitDirectory(_directory: Path, _attributes: BasicFileAttributes): FileVisitResult =
            admitted()

          override def visitFile(_file: Path, attributes: BasicFileAttributes): FileVisitResult =
            val result = admitted()
            result match
              case FileVisitResult.CONTINUE if attributes.isRegularFile =>
                bytes += attributes.size()
                files += 1L
              case _ => ()
            result

          override def visitFileFailed(_file: Path, _failure: IOException): FileVisitResult =
            unreadable += 1L
            admitted()

          override def postVisitDirectory(_directory: Path, failure: IOException): FileVisitResult =
            if failure != null then unreadable += 1L
            FileVisitResult.CONTINUE

        val _ = Disk.walkFileTree(candidate, visitor)
      Measurement(
        bytes = Measurement.Bytes.of(bytes),
        files = Measurement.Files.of(files),
        kind = kind,
        partial = partial,
        unreadable = Measurement.Unreadable.of(unreadable)
      )
    }

object Inspector:
  trait Volumes extends Io:
    def read(root: Root): Option[Measurement.Volume]

  object Volumes:
    def disk: Volumes = new OnDisk

    def fixed(volume: Measurement.Volume): Volumes = new Fixed(volume)

    final private class OnDisk extends Volumes:
      def read(root: Root): Option[Measurement.Volume] = nearest(Path.of(root.text)).map { existing =>
        val store = Disk.getFileStore(existing)
        Measurement.Volume(
          id = Measurement.Volume.Id.of(store.toString),
          total = Measurement.Bytes.of(store.getTotalSpace),
          usable = Measurement.Bytes.of(store.getUsableSpace)
        )
      }

    final private class Fixed(volume: Measurement.Volume) extends Volumes:
      def read(root: Root): Option[Measurement.Volume] =
        val _ = root
        Some(volume)

  final class Budget private (limits: Measurement.Limits, clock: Clock, started: Instant):
    private val spent = AtomicLong(0L)

    private[inspection] def take(): Boolean =
      spent.incrementAndGet() <= Measurement.Entries.rawOf(limits.entries) &&
        Duration.between(started, clock.instant()).toMillis < Measurement.Millis.rawOf(limits.millis)

  object Budget:
    def started(limits: Measurement.Limits, clock: Clock): Budget = new Budget(limits, clock, clock.instant())

  def at(location: Location, root: Root, limits: Measurement.Limits, clock: Clock): Either[Problems, Inspector] =
    sharing(location, root, Budget.started(limits, clock), Volumes.disk)

  def sharing(location: Location, root: Root, budget: Budget, volumes: Volumes): Either[Problems, Inspector] =
    try
      val path = Path.of(root.text).toAbsolutePath.normalize
      val canonical = if Disk.exists(path) then path.toRealPath() else path
      Right(new Inspector(location, canonical, budget, volumes))
    catch case Faults.Caught(fault) => Left(NonEmptyVector.one(StorageProblem.Unmounted(location, root, fault)))

  @tailrec private def nearest(path: Path): Option[Path] =
    if Disk.exists(path, LinkOption.NOFOLLOW_LINKS) then Some(path)
    else
      Option(path.getParent) match
        case None         => None
        case Some(parent) => nearest(parent)

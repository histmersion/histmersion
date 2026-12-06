package com.histmersion.util.storage

import com.histmersion.domain.kernel.capability.Io
import com.histmersion.domain.kernel.problem.{Problem, Problems}
import com.histmersion.kernel.boundary.faults.Faults
import com.histmersion.util.nonempty.NonEmptyVector
import java.nio.file.{Files as Disk, LinkOption, Path, StandardCopyOption, StandardOpenOption}
import java.util.concurrent.atomic.{AtomicLong, AtomicReference}
import scala.jdk.CollectionConverters.*

sealed trait Files extends Io:
  def location: Location
  def path(key: Key): Root
  def directory[A](key: Key)(work: Directory^ ?=> A): Either[Problems, A]
  def read(key: Key): Either[Problems, Content]
  def readable(key: Key): Either[Problems, Unit]
  def write(key: Key, content: Content): Either[Problems, Unit]
  def append(key: Key, content: Content): Either[Problems, Unit]
  def executable(key: Key): Boolean
  def plain(key: Key): Boolean
  def deleteEmpty(key: Key): Either[Problems, Unit]
  def exists(key: Key): Boolean
  def list(prefix: Key): Either[Problems, Vector[Key]]
  def delete(key: Key): Either[Problems, Unit]
  def move(from: Key, to: Key): Either[Problems, Unit]
  def temporary[A](work: Files^ ?=> A): Either[Problems, A]

object Files:
  def mount(location: Location, root: Root): Either[Problems, Files] =
    try Right(Mounted(location, Disk.createDirectories(Path.of(root.text)).toRealPath()))
    catch case Faults.Caught(fault) => Left(NonEmptyVector.one(StorageProblem.Unmounted(location, root, fault)))

  def existing(location: Location, root: Root): Either[Problems, Files] =
    try
      val directory = Path.of(root.text).toAbsolutePath.normalize
      if Disk.isDirectory(directory) then Right(Mounted(location, directory))
      else refused(StorageProblem.Absent(location, root))
    catch case Faults.Caught(fault) => Left(NonEmptyVector.one(StorageProblem.Unmounted(location, root, fault)))

  def inMemory(location: Location): Files =
    Remembered(location, AtomicReference(Map.empty), AtomicLong(0L), Key.Root)

  private def refused[A](problem: Problem): Either[Problems, A] = Left(NonEmptyVector.one(problem))

  final private class Mounted(val location: Location, root: Path) extends Files:
    def path(key: Key): Root = Root.of(at(key).toString)

    def directory[A](key: Key)(work: Directory^ ?=> A): Either[Problems, A] = attempted(key):
      val path = at(key)
      if !Disk.isDirectory(path) then refused(StorageProblem.NotADirectory(location, key))
      else
        val real = path.toRealPath()
        if !real.startsWith(root) then refused(StorageProblem.OutsideRoot(location, key))
        else Right(work(using Directory(real.toFile)))

    private def at(key: Key): Path = if key.isRoot then root else root.resolve(key.text)

    private def guarded[A](key: Key)(body: => Either[Problems, A]): Either[Problems, A] =
      attempted(key):
        if linked(key) then refused(StorageProblem.Linked(location, key))
        else body

    private def attempted[A](key: Key)(body: => Either[Problems, A]): Either[Problems, A] =
      try body
      catch case Faults.Caught(fault) => refused(StorageProblem.Failed(location, key, fault))

    private def linked(key: Key): Boolean =
      key.segments.scanLeft(Key.Root)(_ / _).exists(part => Disk.isSymbolicLink(at(part)))

    def read(key: Key): Either[Problems, Content] = guarded(key):
      val path = at(key)
      if !Disk.exists(path) then refused(StorageProblem.Missing(location, key))
      else if Disk.isDirectory(path) then refused(StorageProblem.NotAFile(location, key))
      else Right(Content.of(IArray.unsafeFromArray(Disk.readAllBytes(path))))

    def readable(key: Key): Either[Problems, Unit] = guarded(key):
      val path = at(key)
      if !Disk.exists(path) then refused(StorageProblem.Missing(location, key))
      else if Disk.isDirectory(path) then refused(StorageProblem.NotAFile(location, key))
      else
        val input = Disk.newInputStream(path)
        try
          val _ = input.read()
          Right(())
        finally input.close()

    def write(key: Key, content: Content): Either[Problems, Unit] = guarded(key):
      val path = at(key)
      if key.isRoot || Disk.isDirectory(path) then refused(StorageProblem.NotAFile(location, key))
      else
        val parent = Disk.createDirectories(path.getParent)
        val staged = Disk.createTempFile(parent, ".write-", ".tmp")
        try
          val _ = Disk.write(staged, Array.from(content.toBytes))
          val _ = Disk.move(staged, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
          Right(())
        finally
          val _ = Disk.deleteIfExists(staged)

    def append(key: Key, content: Content): Either[Problems, Unit] = guarded(key):
      val path = at(key)
      if key.isRoot || Disk.isDirectory(path) then refused(StorageProblem.NotAFile(location, key))
      else
        val _ = Disk.createDirectories(path.getParent)
        val _ = Disk.write(path, Array.from(content.toBytes), StandardOpenOption.CREATE, StandardOpenOption.APPEND)
        Right(())

    def executable(key: Key): Boolean = Disk.isRegularFile(at(key)) && Disk.isExecutable(at(key))

    def plain(key: Key): Boolean = Disk.isRegularFile(at(key), LinkOption.NOFOLLOW_LINKS)

    def deleteEmpty(key: Key): Either[Problems, Unit] = guarded(key):
      val _ = Disk.deleteIfExists(at(key))
      Right(())

    def exists(key: Key): Boolean = !linked(key) && Disk.exists(at(key), LinkOption.NOFOLLOW_LINKS)

    def list(prefix: Key): Either[Problems, Vector[Key]] = guarded(prefix):
      val path = at(prefix)
      if !Disk.isDirectory(path) then Right(Vector.empty)
      else
        val names = Disk.list(path)
        try
          val children = names.iterator.asScala.map(child => Key.parsed(child.getFileName.toString)).toVector
          children.collectFirst { case Left(_) => prefix } match
            case Some(unnamed) => refused(StorageProblem.Unlisted(location, unnamed))
            case None          => Right(children.collect { case Right(name) => prefix / name }.sorted)
        finally names.close()

    def delete(key: Key): Either[Problems, Unit] = guarded(key):
      Right(erase(at(key)))

    private def erase(path: Path): Unit =
      if Disk.isDirectory(path, LinkOption.NOFOLLOW_LINKS) then
        val children = Disk.list(path)
        try children.iterator.asScala.toVector.foreach(erase)
        finally children.close()
      val _ = Disk.deleteIfExists(path)

    def move(from: Key, to: Key): Either[Problems, Unit] = guarded(from):
      guarded(to):
        val source = at(from)
        if !Disk.exists(source, LinkOption.NOFOLLOW_LINKS) then refused(StorageProblem.Missing(location, from))
        else
          val target = at(to)
          val _ = Disk.createDirectories(target.getParent)
          val _ = Disk.move(source, target, StandardCopyOption.ATOMIC_MOVE)
          Right(())

    def temporary[A](work: Files^ ?=> A): Either[Problems, A] = guarded(Key.Root):
      val directory = Disk.createTempDirectory(root, ".temporary-")
      try Right(work(using Mounted(location, directory)))
      finally erase(directory)

  final private class Remembered(
      val location: Location,
      entries: AtomicReference[Map[Key, Content]],
      counter: AtomicLong,
      base: Key
  ) extends Files:
    def path(key: Key): Root = Root.of(s"memory:${location.toString}/${at(key).text}")

    def directory[A](key: Key)(work: Directory^ ?=> A): Either[Problems, A] =
      refused(StorageProblem.NotADirectory(location, key))

    private def at(key: Key): Key = base / key

    private def isDirectory(key: Key): Boolean =
      val full = at(key)
      entries.get.keysIterator.exists(entry => entry != full && entry.within(full))

    def read(key: Key): Either[Problems, Content] =
      entries.get.get(at(key)) match
        case Some(content)            => Right(content)
        case None if isDirectory(key) => refused(StorageProblem.NotAFile(location, key))
        case None                     => refused(StorageProblem.Missing(location, key))

    def readable(key: Key): Either[Problems, Unit] = read(key).map(_ => ())

    def write(key: Key, content: Content): Either[Problems, Unit] =
      if key.isRoot || isDirectory(key) then refused(StorageProblem.NotAFile(location, key))
      else
        val _ = entries.updateAndGet(_.updated(at(key), content))
        Right(())

    def append(key: Key, content: Content): Either[Problems, Unit] =
      if key.isRoot || isDirectory(key) then refused(StorageProblem.NotAFile(location, key))
      else
        val _ = entries.updateAndGet { current =>
          val prior = current.get(at(key)).toVector.flatMap(bytes => Array.from(bytes.toBytes))
          current.updated(at(key), Content.of(IArray.unsafeFromArray((prior ++ Array.from(content.toBytes)).toArray)))
        }
        Right(())

    def executable(key: Key): Boolean = plain(key)

    def plain(key: Key): Boolean = entries.get.contains(at(key))

    def deleteEmpty(key: Key): Either[Problems, Unit] =
      if isDirectory(key) then refused(StorageProblem.NotAFile(location, key)) else delete(key)

    def exists(key: Key): Boolean = entries.get.contains(at(key)) || isDirectory(key)

    def list(prefix: Key): Either[Problems, Vector[Key]] =
      val full = at(prefix)
      val depth = full.segments.length
      Right(
        entries.get.keysIterator
          .filter(entry => entry != full && entry.within(full))
          .map(entry => prefix / entry.segments(depth))
          .toVector
          .distinct
          .sorted
      )

    def delete(key: Key): Either[Problems, Unit] =
      val full = at(key)
      val _ = entries.updateAndGet(_.filterNot((entry, _) => entry.within(full)))
      Right(())

    def move(from: Key, to: Key): Either[Problems, Unit] =
      if !exists(from) then refused(StorageProblem.Missing(location, from))
      else
        val source = at(from)
        val target = at(to)
        val depth = source.segments.length
        val _ = entries.updateAndGet { current =>
          val moved = current.collect {
            case (entry, content) if entry.within(source) =>
              entry.segments.drop(depth).foldLeft(target)((above, segment) => above / segment) -> content
          }
          current.filterNot((entry, _) => entry.within(source)) ++ moved
        }
        Right(())

    def temporary[A](work: Files^ ?=> A): Either[Problems, A] =
      val directory = Key.parsed(s".temporary-${counter.incrementAndGet().toString}").map(at)
      directory match
        case Left(_)     => refused(StorageProblem.Unlisted(location, base))
        case Right(full) =>
          try Right(work(using Remembered(location, entries, counter, full)))
          finally
            val _ = entries.updateAndGet(_.filterNot((entry, _) => entry.within(full)))

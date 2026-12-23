package com.histmersion
package util.storage

import domain.kernel.capability.Io
import domain.kernel.problem.{Problem, Problems}
import kernel.Newtype
import kernel.boundary.faults.Faults
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.{Files as Disk, LinkOption, Path, StandardCopyOption, StandardOpenOption}
import java.nio.file.attribute.{BasicFileAttributes, FileTime, PosixFileAttributeView, PosixFilePermissions}
import java.security.MessageDigest
import java.time.Instant
import java.util.concurrent.atomic.{AtomicLong, AtomicReference}

import scala.caps.SharedCapability
import scala.jdk.CollectionConverters.*

sealed trait Files extends Io:
  def location: Location
  def path(key: Key): Root
  def directory[A](key: Key)(work: Directory^ ?=> A): Either[Problems, A]
  def read(key: Key): Either[Problems, Content]
  def readable(key: Key): Either[Problems, Unit]
  def touch(key: Key, at: Instant): Either[Problems, Unit]
  def stat(key: Key): Either[Problems, Option[Files.Stat]]
  def usable: Either[Problems, Option[Files.Count]]
  def readRange(key: Key, offset: Files.Offset, count: Files.Count): Either[Problems, Content]
  def writeChunks(key: Key, chunks: Files.Chunks^): Either[Problems, Unit]
  def writeStreaming(key: Key, producer: Files.Producer^): Either[Problems, Unit]
  def write(key: Key, content: Content): Either[Problems, Unit]
  def writePrivate(key: Key, content: Content): Either[Problems, Unit]
  def append(key: Key, content: Content): Either[Problems, Unit]
  def executable(key: Key): Boolean
  def plain(key: Key): Boolean
  def deleteEmpty(key: Key): Either[Problems, Unit]
  def folder(key: Key): Either[Problems, Unit]
  def exists(key: Key): Boolean
  def list(prefix: Key): Either[Problems, Vector[Key]]
  def listed(prefix: Key, limit: Files.Count): Either[Problems, Files.Listing]
  def delete(key: Key): Either[Problems, Unit]
  def move(from: Key, to: Key): Either[Problems, Unit]
  def reserve[A](key: Key, pending: Key)(work: Files.Reservation^ ?=> Either[Problems, A]): Either[Problems, A]
  def reservations[A](work: Files.Reservations^ ?=> Either[Problems, A]): Either[Problems, A]
  def temporary[A](work: Files^ ?=> A): Either[Problems, A]
  def chunks(key: Key, chunk: Files.Count): Either[Problems, Files.Chunks^] =
    stat(key) match
      case Left(problems)    => Left(problems)
      case Right(None)       => Left(NonEmptyVector.one(StorageProblem.Missing(location, key)))
      case Right(Some(stat)) =>
        if Files.Count.rawOf(chunk) <= 0L then Left(NonEmptyVector.one(StorageProblem.InvalidRange(location, key)))
        else Right(Files.Reading(this, key, stat, chunk))

  def sha256(key: Key, chunk: Files.Count): Either[Problems, Files.Digest] =
    if Files.Count.rawOf(chunk) <= 0L then Left(NonEmptyVector.one(StorageProblem.InvalidRange(location, key)))
    else
      stat(key).flatMap {
        case None         => Left(NonEmptyVector.one(StorageProblem.Missing(location, key)))
        case Some(before) =>
          val hash = MessageDigest.getInstance("SHA-256")
          var offset = 0L
          var result: Either[Problems, Unit] = Right(())
          val length = Files.Count.rawOf(before.size)
          while offset < length && result.isRight do
            val count = Files.Count.rawOf(chunk).min(length - offset)
            result = readRange(key, Files.Offset.of(offset), Files.Count.of(count)).map { chunk =>
              hash.update(Array.from(chunk.toBytes))
              offset += count
            }
          result.flatMap { _ =>
            stat(key).flatMap {
              case Some(after) if after.version == before.version => Right(Files.Digest.of(hash.digest()))
              case _ => Left(NonEmptyVector.one(StorageProblem.InvalidRange(location, key)))
            }
          }
      }

object Files:
  final private class Reading(files: Files, key: Key, before: Stat, chunk: Count) extends Chunks:
    private val offset = AtomicLong(0L)
    def next(): Either[Problems, Option[Content]] =
      val at = offset.get()
      val length = Count.rawOf(before.size)
      files.stat(key).flatMap {
        case Some(after) if after.version == before.version =>
          if at >= length then Right(None)
          else
            val count = Count.rawOf(chunk).min(length - at)
            files.readRange(key, Offset.of(at), Count.of(count)).flatMap { bytes =>
              if offset.compareAndSet(at, at + count) then Right(Some(bytes))
              else Left(NonEmptyVector.one(StorageProblem.InvalidRange(files.location, key)))
            }
        case _ => Left(NonEmptyVector.one(StorageProblem.InvalidRange(files.location, key)))
      }

  type Digest = Digest.T
  object Digest extends Newtype[String, Pure]:
    private[storage] def of(bytes: Array[Byte]): Digest = carry(
      bytes.iterator.map(byte => f"${byte & 0xff}%02x").mkString
    )
  trait Reservation extends Io:
    def path: Root
    def write(content: Content): Either[Problems, Unit]
    def publish(): Either[Problems, Unit]

  trait Reservations extends Io:
    def stage(key: Key, pending: Key, chunks: Chunks^): Either[Problems, Unit]
    def publish(): Either[Problems, Unit]

  trait Writer extends SharedCapability:
    def append(content: Content): Either[Problems, Unit]

  trait Producer extends SharedCapability:
    def produce(writer: Writer^): Either[Problems, Unit]

  trait Chunks extends SharedCapability:
    def next(): Either[Problems, Option[Content]]

  final case class Stat(size: Count, version: Version, modified: Modified) derives CanEqual

  type Modified = Modified.T
  object Modified extends Newtype[Long, Pure]:
    private[storage] def of(raw: Long): Modified = carry(raw)
    def instant(modified: Modified): Instant = Instant.ofEpochMilli(unwrap(modified))

  type Offset = Offset.T
  object Offset extends Newtype[Long, Pure]:
    private[storage] def rawOf(offset: Offset): Long = unwrap(offset)
    private[storage] def of(raw: Long): Offset = carry(raw)

  type Count = Count.T
  object Count extends Newtype[Long, Pure]:
    private[storage] def rawOf(count: Count): Long = unwrap(count)
    private[storage] def of(raw: Long): Count = carry(raw)

  type Version = Version.T
  object Version extends Newtype[String, Pure]:
    private[storage] def of(text: String): Version = carry(text)

  final case class Listing(children: Vector[Key], rest: Listing.Rest) derives CanEqual

  object Listing:
    enum Rest derives CanEqual:
      case Complete, Truncated

    private[storage] def bounded(children: Vector[Key], limit: Count): Listing =
      val bound = Count.rawOf(limit).max(0L).min(Int.MaxValue.toLong).toInt
      if children.size > bound then Listing(children.take(bound), Rest.Truncated) else Listing(children, Rest.Complete)

  final private case class Entry(content: Content, revision: Long)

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

  def bundled(location: Location, loader: ClassLoader, directory: Key): Either[Problems, Files] =
    val read = resource(location, loader, directory / Key("index.txt")).map(index =>
      index.text.linesIterator
        .map(_.trim)
        .filter(_.nonEmpty)
        .toVector
        .map(line =>
          Key
            .parsed(line)
            .left
            .map(_ => NonEmptyVector.one(StorageProblem.Unlisted(location, directory)))
            .flatMap(key => resource(location, loader, directory / key).map(content => key -> content))
        )
    )
    read match
      case Left(problems) => Left(problems)
      case Right(entries) =>
        NonEmptyVector.from(entries.flatMap(_.left.toOption.toVector.flatMap(_.toVector))) match
          case Some(problems) => Left(problems)
          case None => Right(Bundled(location, directory, entries.collect { case Right(entry) => entry }.toMap))

  def resource(location: Location, loader: ClassLoader, key: Key): Either[Problems, Content] =
    try
      Option(loader.getResourceAsStream(key.text)) match
        case None         => refused(StorageProblem.Missing(location, key))
        case Some(stream) =>
          try Right(Content.of(IArray.unsafeFromArray(stream.readAllBytes())))
          finally stream.close()
    catch case Faults.Caught(fault) => refused(StorageProblem.Failed(location, key, fault))

  def temporary[A](location: Location)(work: Files^ ?=> A): Either[Problems, A] =
    try
      val directory = Disk.createTempDirectory("histmersion-").toRealPath()
      try Right(work(using Mounted(location, directory)))
      finally erase(directory)
    catch case Faults.Caught(fault) => refused(StorageProblem.Failed(location, Key.Root, fault))

  private def erase(path: Path): Unit =
    if Disk.isDirectory(path, LinkOption.NOFOLLOW_LINKS) then
      val children = Disk.list(path)
      try children.iterator.asScala.foreach(erase)
      finally children.close()
    val _ = Disk.deleteIfExists(path)

  private def refused[A](problem: Problem): Either[Problems, A] = Left(NonEmptyVector.one(problem))

  final private class Mounted(val location: Location, root: Path) extends Files:
    def path(key: Key): Root = Root.of(at(key).toString)

    def usable: Either[Problems, Option[Count]] = guarded(Key.Root):
      Right(Some(Count.of(Disk.getFileStore(root).getUsableSpace)))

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

    def touch(key: Key, at: Instant): Either[Problems, Unit] = guarded(key):
      val _ = Disk.setLastModifiedTime(this.at(key), FileTime.from(at))
      Right(())

    def stat(key: Key): Either[Problems, Option[Stat]] = guarded(key):
      val path = at(key)
      if !Disk.exists(path) then Right(None)
      else
        val attributes = Disk.readAttributes(path, classOf[BasicFileAttributes])
        if !attributes.isRegularFile then refused(StorageProblem.NotAFile(location, key))
        else
          Right(
            Some(
              Stat(
                Count.of(attributes.size()),
                Version.of(
                  s"${attributes.size().toString}:${attributes.lastModifiedTime().toString}:${Option(attributes.fileKey()).fold("")(_.toString)}"
                ),
                Modified.of(attributes.lastModifiedTime().toMillis)
              )
            )
          )

    def readRange(key: Key, offset: Offset, count: Count): Either[Problems, Content] = guarded(key):
      val start = Offset.rawOf(offset)
      val length = Count.rawOf(count)
      val path = at(key)
      if !Disk.exists(path) then refused(StorageProblem.Missing(location, key))
      else if Disk.isDirectory(path) then refused(StorageProblem.NotAFile(location, key))
      else if start < 0L || length < 0L || length > Int.MaxValue.toLong then
        refused(StorageProblem.InvalidRange(location, key))
      else
        val channel = FileChannel.open(path)
        try
          if start > channel.size() || length > channel.size() - start then
            refused(StorageProblem.InvalidRange(location, key))
          else
            val buffer = ByteBuffer.allocate(length.toInt)
            val _ = channel.position(start)
            var ended = false
            while buffer.hasRemaining && !ended do ended = channel.read(buffer) < 0
            if ended then refused(StorageProblem.InvalidRange(location, key))
            else Right(Content.of(IArray.unsafeFromArray(buffer.array())))
        finally channel.close()

    private def copyPermissions(from: Path, to: Path): Unit =
      Option(Disk.getFileAttributeView(from, classOf[PosixFileAttributeView], LinkOption.NOFOLLOW_LINKS))
        .filter(_ => Disk.isRegularFile(from, LinkOption.NOFOLLOW_LINKS))
        .foreach(view =>
          val _ = Disk.setPosixFilePermissions(to, view.readAttributes().permissions())
        )

    def writeChunks(key: Key, chunks: Chunks^): Either[Problems, Unit] = guarded(key):
      val path = at(key)
      if key.isRoot || Disk.isDirectory(path) then refused(StorageProblem.NotAFile(location, key))
      else
        val parent = Disk.createDirectories(path.getParent)
        val staged = Disk.createTempFile(parent, ".write-", ".tmp")
        try
          val output = Disk.newOutputStream(staged)
          val result = try
            var result: Either[Problems, Unit] = Right(())
            var finished = false
            while !finished && result.isRight do
              chunks.next() match
                case Left(problems)       => result = Left(problems)
                case Right(None)          => finished = true
                case Right(Some(content)) => output.write(Array.from(content.toBytes))
            result
          finally output.close()
          result.map { _ =>
            copyPermissions(from = path, to = staged)
            val _ = Disk.move(staged, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
          }
        finally
          val _ = Disk.deleteIfExists(staged)

    def writeStreaming(key: Key, producer: Producer^): Either[Problems, Unit] = guarded(key):
      val path = at(key)
      if key.isRoot || Disk.isDirectory(path) then refused(StorageProblem.NotAFile(location, key))
      else
        val parent = Disk.createDirectories(path.getParent)
        val staged = Disk.createTempFile(parent, ".write-", ".tmp")
        try
          val output = Disk.newOutputStream(staged)
          val writer = new Writer:
            def append(content: Content): Either[Problems, Unit] = guarded(key):
              output.write(Array.from(content.toBytes))
              Right(())
          val result = try producer.produce(writer)
          finally output.close()
          result.map { _ =>
            copyPermissions(from = path, to = staged)
            val _ = Disk.move(staged, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
          }
        finally
          val _ = Disk.deleteIfExists(staged)

    def write(key: Key, content: Content): Either[Problems, Unit] = guarded(key):
      val path = at(key)
      if key.isRoot || Disk.isDirectory(path) then refused(StorageProblem.NotAFile(location, key))
      else
        val parent = Disk.createDirectories(path.getParent)
        val staged = Disk.createTempFile(parent, ".write-", ".tmp")
        try
          val _ = Disk.write(staged, Array.from(content.toBytes))
          copyPermissions(from = path, to = staged)
          val _ = Disk.move(staged, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
          Right(())
        finally
          val _ = Disk.deleteIfExists(staged)

    def writePrivate(key: Key, content: Content): Either[Problems, Unit] = guarded(key):
      val path = at(key)
      if key.isRoot || Disk.isDirectory(path) then refused(StorageProblem.NotAFile(location, key))
      else
        val parent = Disk.createDirectories(path.getParent)
        val staged = Disk.createTempFile(parent, ".write-", ".tmp")
        try
          Option(Disk.getFileAttributeView(staged, classOf[PosixFileAttributeView], LinkOption.NOFOLLOW_LINKS))
            .foreach(view => view.setPermissions(PosixFilePermissions.fromString("rw-------")))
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

    def folder(key: Key): Either[Problems, Unit] = guarded(key):
      val _ = Disk.createDirectories(at(key))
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

    def listed(prefix: Key, limit: Count): Either[Problems, Listing] = guarded(prefix):
      val path = at(prefix)
      if !Disk.isDirectory(path) then Right(Listing(Vector.empty, Listing.Rest.Complete))
      else
        val bound = Count.rawOf(limit).max(0L).min(Long.MaxValue - 1L)
        val names = Disk.list(path)
        try
          val read = names.limit(bound + 1L).iterator.asScala.toVector
          val children = read
            .take(bound.min(Int.MaxValue.toLong).toInt)
            .flatMap(child => Key.parsed(child.getFileName.toString).toOption)
            .map(name => prefix / name)
            .sorted
          Right(Listing(children, if read.size.toLong > bound then Listing.Rest.Truncated else Listing.Rest.Complete))
        finally names.close()

    def delete(key: Key): Either[Problems, Unit] = guarded(key):
      Right(erase(at(key)))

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

    def reserve[A](key: Key, pending: Key)(work: Reservation^ ?=> Either[Problems, A]): Either[Problems, A] =
      guarded(key):
        guarded(pending):
          if key == pending || exists(key) || exists(pending) then refused(StorageProblem.NotAFile(location, key))
          else
            val _ = Disk.createDirectories(at(pending).getParent)
            val staged = Disk.createFile(at(pending))
            val reservation = new Reservation:
              def path: Root = Root.of(staged.toString)
              def write(content: Content): Either[Problems, Unit] = Mounted.this.write(pending, content)
              def publish(): Either[Problems, Unit] = guarded(key):
                guarded(pending):
                  val _ = Disk.createLink(at(key), staged)
                  Right(())
            try work(using reservation)
            finally
              val _ = Disk.deleteIfExists(staged)

    def reservations[A](work: Reservations^ ?=> Either[Problems, A]): Either[Problems, A] =
      val staged = AtomicReference(Vector.empty[(Key, Key)])
      val published = AtomicReference(Vector.empty[(Key, Key)])
      val batch = new Reservations:
        def stage(key: Key, pending: Key, chunks: Chunks^): Either[Problems, Unit] = guarded(key):
          guarded(pending):
            val claimed = staged.get().flatMap((key, pending) => Vector(key, pending))
            if key.isRoot || pending.isRoot || key.within(pending) || pending.within(key) || exists(key) || exists(
                pending
              ) ||
              claimed.exists(previous =>
                key.within(previous) || previous.within(key) ||
                  pending.within(previous) || previous.within(pending)
              ) || published.get().nonEmpty
            then refused(StorageProblem.NotAFile(location, key))
            else
              val _ = Disk.createDirectories(at(pending).getParent)
              val _ = Disk.createFile(at(pending))
              val _ = staged.updateAndGet(_ :+ (key -> pending))
              writeChunks(pending, chunks)

        def publish(): Either[Problems, Unit] =
          staged.get().foldLeft[Either[Problems, Unit]](Right(())) { (done, pair) =>
            done.flatMap { _ =>
              val (key, pending) = pair
              guarded(key) {
                guarded(pending) {
                  val _ = Disk.createDirectories(at(key).getParent)
                  val _ = Disk.createLink(at(key), at(pending))
                  val _ = published.updateAndGet(_ :+ pair)
                  Right(())
                }
              }
            }
          }
      var committed = false
      try
        val answer = work(using batch)
        committed = answer.isRight
        answer
      finally
        if !committed then
          published.get().reverse.foreach { (key, pending) =>
            if Disk.exists(at(key), LinkOption.NOFOLLOW_LINKS) && Disk.isSameFile(at(key), at(pending)) then
              val _ = Disk.deleteIfExists(at(key))
          }
        staged.get().reverse.foreach { (_, pending) =>
          val _ = Disk.deleteIfExists(at(pending))
        }

  final private class Remembered(
      val location: Location,
      entries: AtomicReference[Map[Key, Entry]],
      counter: AtomicLong,
      base: Key
  ) extends Files:
    def path(key: Key): Root = Root.of(s"memory:${location.toString}/${at(key).text}")

    def directory[A](key: Key)(work: Directory^ ?=> A): Either[Problems, A] =
      refused(StorageProblem.NotADirectory(location, key))

    private def at(key: Key): Key = base / key

    def usable: Either[Problems, Option[Count]] = Right(None)

    private def isDirectory(key: Key): Boolean =
      val full = at(key)
      entries.get.keysIterator.exists(entry => entry != full && entry.within(full))

    def read(key: Key): Either[Problems, Content] =
      entries.get.get(at(key)) match
        case Some(entry)              => Right(entry.content)
        case None if isDirectory(key) => refused(StorageProblem.NotAFile(location, key))
        case None                     => refused(StorageProblem.Missing(location, key))

    def readable(key: Key): Either[Problems, Unit] = read(key).map(_ => ())

    def touch(key: Key, at: Instant): Either[Problems, Unit] =
      val _ = at
      val current = entries.get.get(this.at(key))
      current match
        case None        => refused(StorageProblem.Missing(location, key))
        case Some(entry) => write(key, entry.content)

    def stat(key: Key): Either[Problems, Option[Stat]] =
      if isDirectory(key) then refused(StorageProblem.NotAFile(location, key))
      else
        Right(
          entries.get
            .get(at(key))
            .map(entry =>
              Stat(
                Count.of(entry.content.size),
                Version.of(entry.revision.toString),
                Modified.of(entry.revision)
              )
            )
        )

    def readRange(key: Key, offset: Offset, count: Count): Either[Problems, Content] =
      read(key).flatMap { content =>
        val start = Offset.rawOf(offset)
        val length = Count.rawOf(count)
        if start < 0L || length < 0L || start > content.size || length > content.size - start then
          refused(StorageProblem.InvalidRange(location, key))
        else Right(Content.of(content.toBytes.slice(start.toInt, (start + length).toInt)))
      }

    def writeChunks(key: Key, chunks: Chunks^): Either[Problems, Unit] =
      var content = Vector.empty[Byte]
      var result: Either[Problems, Unit] = Right(())
      var finished = false
      while !finished && result.isRight do
        chunks.next() match
          case Left(problems)    => result = Left(problems)
          case Right(None)       => finished = true
          case Right(Some(next)) => content = content ++ next.toBytes.toVector
      result.flatMap(_ => write(key, Content.ofVector(content)))

    def writeStreaming(key: Key, producer: Producer^): Either[Problems, Unit] =
      val content = AtomicReference(Vector.empty[Byte])
      val writer = new Writer:
        def append(next: Content): Either[Problems, Unit] =
          val _ = content.updateAndGet(_ ++ next.toBytes.toVector)
          Right(())
      producer.produce(writer).flatMap(_ => write(key, Content.ofVector(content.get())))

    def write(key: Key, content: Content): Either[Problems, Unit] =
      if key.isRoot || isDirectory(key) then refused(StorageProblem.NotAFile(location, key))
      else
        val entry = Entry(content, counter.incrementAndGet())
        val _ = entries.updateAndGet(_.updated(at(key), entry))
        Right(())

    def writePrivate(key: Key, content: Content): Either[Problems, Unit] = write(key, content)

    def append(key: Key, content: Content): Either[Problems, Unit] =
      if key.isRoot || isDirectory(key) then refused(StorageProblem.NotAFile(location, key))
      else
        val revision = counter.incrementAndGet()
        val _ = entries.updateAndGet { current =>
          val prior = current.get(at(key)).toVector.flatMap(entry => Array.from(entry.content.toBytes))
          current.updated(
            at(key),
            Entry(Content.of(IArray.unsafeFromArray((prior ++ Array.from(content.toBytes)).toArray)), revision)
          )
        }
        Right(())

    def executable(key: Key): Boolean = plain(key)

    def plain(key: Key): Boolean = entries.get.contains(at(key))

    def deleteEmpty(key: Key): Either[Problems, Unit] =
      if isDirectory(key) then refused(StorageProblem.NotAFile(location, key)) else delete(key)

    def folder(key: Key): Either[Problems, Unit] =
      if plain(key) then refused(StorageProblem.NotADirectory(location, key)) else Right(())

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

    def listed(prefix: Key, limit: Count): Either[Problems, Listing] =
      list(prefix).map(children => Listing.bounded(children, limit))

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

    def reserve[A](key: Key, pending: Key)(work: Reservation^ ?=> Either[Problems, A]): Either[Problems, A] =
      val before = entries.get()
      if key == pending || exists(key) || exists(pending) ||
        !entries.compareAndSet(before, before.updated(at(pending), Entry(Content.utf8(""), counter.incrementAndGet())))
      then refused(StorageProblem.NotAFile(location, key))
      else
        val reservation = new Reservation:
          def path: Root = Remembered.this.path(pending)
          def write(content: Content): Either[Problems, Unit] = Remembered.this.write(pending, content)
          def publish(): Either[Problems, Unit] =
            val current = entries.get()
            current.get(at(pending)) match
              case None          => refused(StorageProblem.Missing(location, pending))
              case Some(content) =>
                if current.keysIterator
                    .exists(_.within(at(key))) || !entries.compareAndSet(current, current.updated(at(key), content))
                then refused(StorageProblem.NotAFile(location, key))
                else Right(())
        try work(using reservation)
        finally
          val _ = entries.updateAndGet(_ - at(pending))

    def reservations[A](work: Reservations^ ?=> Either[Problems, A]): Either[Problems, A] =
      val staged = AtomicReference(Vector.empty[(Key, Key)])
      val published = AtomicReference(Map.empty[Key, Entry])
      val batch = new Reservations:
        def stage(key: Key, pending: Key, chunks: Chunks^): Either[Problems, Unit] =
          val before = entries.get()
          val claimed = staged.get().flatMap((key, pending) => Vector(key, pending))
          if key.isRoot || pending.isRoot || key.within(pending) || pending.within(key) || exists(key) || exists(
              pending
            ) ||
            claimed.exists(previous =>
              key.within(previous) || previous.within(key) ||
                pending.within(previous) || previous.within(pending)
            ) || published.get().nonEmpty ||
            !entries.compareAndSet(
              before,
              before.updated(at(pending), Entry(Content.utf8(""), counter.incrementAndGet()))
            )
          then refused(StorageProblem.NotAFile(location, key))
          else
            val _ = staged.updateAndGet(_ :+ (key -> pending))
            writeChunks(pending, chunks)

        def publish(): Either[Problems, Unit] =
          staged.get().foldLeft[Either[Problems, Unit]](Right(())) { (done, pair) =>
            done.flatMap { _ =>
              val (key, pending) = pair
              val before = entries.get()
              before.get(at(pending)) match
                case None          => refused(StorageProblem.Missing(location, pending))
                case Some(content) =>
                  if exists(key) || !entries.compareAndSet(before, before.updated(at(key), content)) then
                    refused(StorageProblem.NotAFile(location, key))
                  else
                    val _ = published.updateAndGet(_.updated(at(key), content))
                    Right(())
            }
          }
      var committed = false
      try
        val answer = work(using batch)
        committed = answer.isRight
        answer
      finally
        val _ = entries.updateAndGet { current =>
          val retained = if committed then current
          else current.filterNot((key, entry) => published.get().get(key).exists(_ eq entry))
          retained -- staged.get().map((_, pending) => at(pending))
        }

  final private class Bundled(val location: Location, directory: Key, entries: Map[Key, Content]) extends Files:
    def path(key: Key): Root = Root.of(s"resource:${(directory / key).text}")
    def directory[A](key: Key)(work: Directory^ ?=> A): Either[Problems, A] =
      refused(StorageProblem.NotADirectory(location, key))

    private def isDirectory(key: Key): Boolean = entries.keysIterator.exists(entry => entry != key && entry.within(key))

    def read(key: Key): Either[Problems, Content] =
      entries.get(key) match
        case Some(content)            => Right(content)
        case None if isDirectory(key) => refused(StorageProblem.NotAFile(location, key))
        case None                     => refused(StorageProblem.Missing(location, key))

    def readable(key: Key): Either[Problems, Unit] = read(key).map(_ => ())
    def touch(key: Key, at: Instant): Either[Problems, Unit] = refused(StorageProblem.ReadOnly(location, key))

    def stat(key: Key): Either[Problems, Option[Stat]] =
      if isDirectory(key) then refused(StorageProblem.NotAFile(location, key))
      else
        Right(
          entries
            .get(key)
            .map(content => Stat(Count.of(content.size), Version.of(content.size.toString), Modified.of(0L)))
        )

    def usable: Either[Problems, Option[Count]] = Right(None)

    def readRange(key: Key, offset: Offset, count: Count): Either[Problems, Content] =
      read(key).flatMap { content =>
        val start = Offset.rawOf(offset)
        val length = Count.rawOf(count)
        if start < 0L || length < 0L || start > content.size || length > content.size - start then
          refused(StorageProblem.InvalidRange(location, key))
        else Right(Content.of(content.toBytes.slice(start.toInt, (start + length).toInt)))
      }

    def writeChunks(key: Key, chunks: Chunks^): Either[Problems, Unit] =
      refused(StorageProblem.ReadOnly(location, key))
    def writeStreaming(key: Key, producer: Producer^): Either[Problems, Unit] =
      refused(StorageProblem.ReadOnly(location, key))
    def write(key: Key, content: Content): Either[Problems, Unit] = refused(StorageProblem.ReadOnly(location, key))
    def writePrivate(key: Key, content: Content): Either[Problems, Unit] =
      refused(StorageProblem.ReadOnly(location, key))
    def append(key: Key, content: Content): Either[Problems, Unit] = refused(StorageProblem.ReadOnly(location, key))
    def executable(key: Key): Boolean = false
    def plain(key: Key): Boolean = entries.contains(key)
    def deleteEmpty(key: Key): Either[Problems, Unit] = refused(StorageProblem.ReadOnly(location, key))
    def folder(key: Key): Either[Problems, Unit] = refused(StorageProblem.ReadOnly(location, key))
    def exists(key: Key): Boolean = entries.contains(key) || isDirectory(key)

    def list(prefix: Key): Either[Problems, Vector[Key]] =
      val depth = prefix.segments.length
      Right(
        entries.keysIterator
          .filter(entry => entry != prefix && entry.within(prefix))
          .map(entry => prefix / entry.segments(depth))
          .toVector
          .distinct
          .sorted
      )

    def listed(prefix: Key, limit: Count): Either[Problems, Listing] =
      list(prefix).map(children => Listing.bounded(children, limit))
    def delete(key: Key): Either[Problems, Unit] = refused(StorageProblem.ReadOnly(location, key))
    def move(from: Key, to: Key): Either[Problems, Unit] = refused(StorageProblem.ReadOnly(location, from))
    def reserve[A](key: Key, pending: Key)(work: Reservation^ ?=> Either[Problems, A]): Either[Problems, A] =
      refused(StorageProblem.ReadOnly(location, key))
    def reservations[A](work: Reservations^ ?=> Either[Problems, A]): Either[Problems, A] =
      refused(StorageProblem.ReadOnly(location, Key.Root))
    def temporary[A](work: Files^ ?=> A): Either[Problems, A] = refused(StorageProblem.ReadOnly(location, Key.Root))

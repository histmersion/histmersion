package com.histmersion
package util.storage
import com.histmersion.util.problem.{External, Problem}
import com.histmersion.util.problem.Text.sentence

import com.histmersion.ByteCount

import java.time.Instant
import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.string.Match
import java.io.InputStream
import java.security.{DigestOutputStream, MessageDigest}
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{atBoundary, BoundaryKind}
import com.histmersion.lint.{tolerated, LintRule}
import com.histmersion.TwoCases

trait Store:
  def location: Location

  def where(key: Store.Key = Store.Key.Root): Blob.Location

  def sub(prefix: Store.Key): Store

  def exists(key: Store.Key): Boolean
  def isFile(key: Store.Key): Boolean
  def isDirectory(key: Store.Key): Boolean

  def isLink(key: Store.Key): Boolean

  def isExecutable(key: Store.Key): Boolean

  def stat(key: Store.Key): Option[Stored]

  def get(key: Store.Key): Option[Blob]

  def list(prefix: Store.Key = Store.Key.Root): List[Stored]

  def walk(prefix: Store.Key = Store.Key.Root): List[Stored]

  def put(
      key: Store.Key,
      bytes: ByteSource.Content
  ): Either[Store.Error, Stored]

  def write(
      key: Store.Key,
      bytes: ByteSource.Content
  ): Either[Store.Error, Stored]

  def reserve(
      key: Store.Key,
      temp: TempName = TempName.Fixed,
      throughLink: Store.ThroughLink = Store.ThroughLink.Direct
  ): Either[Store.Error, Reservation]

  def move(
      from: Store.Key,
      to: Store.Key
  ): Either[Store.Error, Unit]

  def copy(
      from: Store.Key,
      to: Store.Key,
      keepAttributes: Store.KeepPermissions = Store.KeepPermissions.DefaultPermissions
  ): Either[Store.Error, Unit]

  def makeDirectory(
      prefix: Store.Key = Store.Key.Root
  ): Either[Store.Error, Unit]

  def delete(key: Store.Key): Boolean

  def deleteTree(prefix: Store.Key): Option[ByteCount]

  def touch(key: Store.Key, at: Instant): Unit

  def size: ByteCount

  def usableSpace: ByteCount

  def measure(budget: MeasureBudget): Store.Measure

  def volume: Option[Store.Volume]

  def names(prefix: Store.Key = Store.Key.Root): List[Store.EntryName]

  def prune(rule: PruneRule): PruneReport

  private[util] def onDisk(
      key: Store.Key
  ): Either[Store.Error, java.nio.file.Path]

  final private[util] def onDiskFile(
      key: Store.Key
  ): Either[Store.Error, HandedFile] = onDisk(key).map(_.toFile)

@atBoundary(BoundaryKind.Process, "reads and writes one named place's files, atomically")
object Store:
  type EntryName = EntryName.T
  object EntryName extends Newtype[String, Pure]
  enum KeepPermissions derives CanEqual:
    case KeepPermissions, DefaultPermissions
  object KeepPermissions extends TwoCases[KeepPermissions]:
    extension (keepPermissions: KeepPermissions) def keepPermissions: Boolean = keepPermissions == KeepPermissions
  enum ThroughLink derives CanEqual:
    case ThroughLink, Direct
  object ThroughLink extends TwoCases[ThroughLink]:
    extension (throughLink: ThroughLink) def throughLink: Boolean = throughLink == ThroughLink

  final class Contents(store: Store) extends ContentStore:

    @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
    def find(sha256: Sha256): Option[(ByteSource, ContentStore.Ext)] =
      store
        .list()
        .find(s => s.isFile && s.key.name.value.startsWith(sha256.value + "."))
        .flatMap(s => store.get(s.key))
        .map(b => b.asSource -> ContentStore.Ext(b.key.name.value.drop(sha256.value.length + 1)))

    @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
    def store(sha256: Sha256, ext: ContentStore.Ext, in: InputStream): Either[Problem, Unit] =
      if find(sha256).isDefined then
        val _ = in.transferTo(java.io.OutputStream.nullOutputStream())
        Right(())
      else
        scala.util
          .Try {
            Key.of(s"$sha256.${ContentStore.safeExt(ext)}").flatMap { key =>
              store.reserve(key, TempName.Unique).left.map(e => e.message).flatMap { r =>
                try
                  val md = MessageDigest.getInstance("SHA-256")
                  val out = DigestOutputStream(r.output(), md)
                  try { val _ = in.transferTo(out) }
                  finally out.close()
                  val actual = ContentStore.hex(ContentStore.Digest(md.digest()))
                  if actual != sha256 then
                    Left(
                      Problem.Io
                        .Hashed(Problem.Io.Path.of(store.where(key)), Problem.Raw.of(sha256), Problem.Raw.of(actual))
                    )
                  else r.commit().left.map(e => e.message).map(_ => ())
                finally r.close()
              }
            }
          }
          .toEither
          .left
          .map(e =>
            Problem.Io.File(Problem.Io.Access.Write, Problem.Io.Path.of(store.where()), External.Reported.of(e))
          )
          .flatten

  enum Error(val message: Problem):
    case NotFound(where: Error.NotFound.Where)
        extends Error(Problem.Io.Wrong(Problem.Io.Path.of(where), Problem.Io.Kind.Present))
    case NotAFile(where: Error.NotAFile.Where)
        extends Error(Problem.Io.Wrong(Problem.Io.Path.of(where), Problem.Io.Kind.File))
    case Failed(reason: Problem) extends Error(reason)

    case NotOnDisk(where: Error.NotOnDisk.Where)
        extends Error(Problem.Io.Wrong(Problem.Io.Path.of(where), Problem.Io.Kind.OnDisk))

  object Error:
    object NotFound:
      export Blob.Location as Where

    object NotAFile:
      export Blob.Location as Where

    object NotOnDisk:
      export Blob.Location as Where

  type StoreKeyRule = Match["|(?!\\.{1,2}(/|$))[^/\\\\\\x00]+(/(?!\\.{1,2}(/|$))[^/\\\\\\x00]+)*"]

  type Key = Key.T

  object Key extends Newtype[String, StoreKeyRule]:
    type Segment = Segment.T
    object Segment extends Newtype[String, Pure]

    val Root: Key = applyUnsafe("")

    def of(segments: String*): Either[Problem, Key] =
      checked(segments.filter(_.nonEmpty).mkString("/")).left.map(Problem.Invalid.malformed)

    extension (key: Key)
      def isRoot: Boolean = key.value.isEmpty

      def /(child: String): Either[Problem, Key] = of(key.value, child)

      @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
      def child(name: EntryName): Key =
        (key / name.value).fold(e => throw IllegalArgumentException(e.sentence), identity)

      def segments: List[Segment] = if key.isRoot then Nil else key.value.split('/').toList.map(Segment(_))

      def name: EntryName = EntryName(segments.lastOption.fold("")(_.value))

      def parent: Key = applyUnsafe(segments.dropRight(1).mkString("/"))

      @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
      def withSuffix(suffix: TempName.Suffixed.Suffix): Key = parent.child(EntryName(name.value + suffix.value))

      def within(prefix: Key): Boolean =
        prefix.isRoot || key.value == prefix.value || key.value.startsWith(prefix.value + "/")

      def relativeTo(prefix: Key): Key =
        if prefix.isRoot then key else applyUnsafe(key.value.drop(prefix.value.length).stripPrefix("/"))

  final case class Measure(
      bytes: ByteCount,
      files: Measure.Files,
      exists: Measure.Exists,
      partial: Measure.Partial = Measure.Partial.Complete,
      unreadable: Measure.Unreadable = Measure.Unreadable(0)
  )

  object Measure:
    type Files = Files.T
    object Files extends Newtype[Long, Pure]
    enum Exists derives CanEqual:
      case Exists, Missing
    object Exists extends TwoCases[Exists]:
      extension (exists: Exists) def exists: Boolean = exists == Exists
    enum Partial derives CanEqual:
      case Partial, Complete
    object Partial extends TwoCases[Partial]:
      extension (partial: Partial) def partial: Boolean = partial == Partial
    type Unreadable = Unreadable.T
    object Unreadable extends Newtype[Int, Pure]

    val absent: Measure = Measure(ByteCount.zero, Files(0L), exists = Exists.Missing)

  final case class Volume(id: Volume.Id, total: ByteCount, usable: ByteCount)

  object Volume:
    type Id = Id.T
    object Id extends Newtype[String, Pure]

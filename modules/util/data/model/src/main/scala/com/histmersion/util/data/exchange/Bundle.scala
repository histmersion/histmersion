package com.histmersion
package util.data.exchange

import domain.kernel.entity.Id
import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import util.data.backup.Backup
import util.data.registry.Contribution
import util.database.Schema
import util.identity.Origin
import util.nonempty.NonEmptyVector
import util.storage.Root

import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.Positive

import java.time.{Clock, Duration, Instant, LocalDate, ZoneOffset}
import java.time.temporal.ChronoUnit
import java.util.UUID

import scala.caps.SharedCapability

sealed trait Bundle

object Bundle:
  export Backup.{Bytes, Digest}

  type Format = Format.T
  object Format extends Newtype[String, Pure]:
    def current: Format = Format("histmersion-bundle")

  type Version = Version.T
  object Version extends Newtype[Int, Pure]:
    def current: Version = Version(2)
    def compatible(version: Version): Either[Problems, Unit] =
      if unwrap(version) > unwrap(current) then Left(NonEmptyVector.one(Refused.NewerFormat(version))) else Right(())

  type Time = Time.T
  object Time extends Newtype[Instant, Pure]:
    def now(clock: Clock): Time = carry(clock.instant())
    def startOf(day: LocalDate): Time = carry(day.atStartOfDay(ZoneOffset.UTC).toInstant)
    def advanced(now: Time, previous: Option[Time]): Time =
      val instant = unwrap(now).truncatedTo(ChronoUnit.MICROS)
      carry(
        previous.fold(instant)(before =>
          if instant.isAfter(unwrap(before)) then instant else unwrap(before).plusNanos(1000L)
        )
      )
    private[exchange] def at(instant: Instant): Time = carry(instant)
    def newer[A](value: A, time: Time, since: Option[Time]): Option[A] =
      Option.when(since.forall(previous => unwrap(time).isAfter(unwrap(previous))))(value)

  type Payload = Payload.T
  object Payload extends Newtype[String, Pure]:
    private[data] def text(payload: Payload): String = unwrap(payload)
    private[data] def read(text: String): Payload = carry(text)

  type Cursor = Cursor.T
  object Cursor extends Newtype[String, Pure]:
    def codepoint: Ordering[Cursor] = Ordering.fromLessThan { (left, right) =>
      val a = unwrap(left).codePoints().iterator()
      val b = unwrap(right).codePoints().iterator()
      var result = 0
      while result == 0 && a.hasNext && b.hasNext do result = Integer.compare(a.nextInt(), b.nextInt())
      if result != 0 then result < 0 else !a.hasNext && b.hasNext
    }

  type PageSize = PageSize.T
  object PageSize extends Newtype[Int, Positive]:
    def first[A](size: PageSize, rows: Vector[A]): Vector[A] = rows.take(unwrap(size))

  final case class Scope(since: Option[Time]) derives CanEqual
  final case class Instance(id: Id[Origin], label: Option[Origin.Label]) derives CanEqual
  final case class Reference(
      places: Reference.Count,
      placesDigest: Option[Reference.Digest],
      periods: Reference.Count,
      periodsDigest: Option[Reference.Digest]
  ) derives CanEqual

  object Reference:
    type Count = Count.T
    object Count extends Newtype[Int, Pure]
    type Digest = Digest.T
    object Digest extends Newtype[String, Pure]

  final case class Metadata(schemaVersion: Schema.Version, instance: Instance, asOf: Option[Time], reference: Reference)
      derives CanEqual
  final case class File(path: Entry.Name, lines: File.Lines, bytes: Bytes, sha256: Digest) derives CanEqual
  object File:
    type Lines = Lines.T
    object Lines extends Newtype[Int, Pure]:
      private[exchange] def of(count: Int): Lines = carry(count)

  final case class Blobs(count: Blobs.Count, bytes: Bytes) derives CanEqual
  object Blobs:
    type Count = Count.T
    object Count extends Newtype[Int, Pure]:
      private[exchange] def of(count: Int): Count = carry(count)

  final case class Manifest(
      format: Format,
      formatVersion: Version,
      schemaVersion: Schema.Version,
      bundleId: Id[Bundle],
      instance: Instance,
      since: Option[Time],
      asOf: Option[Time],
      files: Vector[File],
      blobs: Blobs,
      reference: Reference
  ) derives CanEqual

  final case class Blob(sha256: Digest, bytes: Bytes) derives CanEqual
  type Uid = Uid.T
  object Uid extends Newtype[UUID, Pure]
  final case class References(uid: Option[Uid], targets: Vector[Uid], blobs: Vector[Digest])
  final case class Row(cursor: Cursor, payload: Payload, blobs: Vector[Blob]) derives CanEqual
  final case class Page(rows: Vector[Row], next: Option[Cursor]) derives CanEqual
  final case class Settings(
      directory: Root,
      stale: Duration,
      page: PageSize,
      chunk: Chunk,
      upload: Bytes,
      record: Bytes,
      manifest: Bytes
  ) derives CanEqual

  type Chunk = Chunk.T
  object Chunk extends Newtype[Int, Positive]:
    def bounded(chunk: Chunk): Chunk = chunk
    private[exchange] def count(chunk: Chunk): Int = unwrap(chunk)

  enum Check derives CanEqual:
    case Passed, Failed

  final case class Verified(
      ok: Check,
      manifest: Option[Manifest],
      blobsChecked: Blobs.Count,
      problems: Vector[Problems]
  )
  final case class Upload(sha256: Digest, bytes: Bytes, manifest: Option[Manifest], problems: Vector[Problems])
  final case class Export(sha256: Digest, bytes: Bytes, manifest: Manifest, problems: Vector[Problems])

  trait Input extends SharedCapability:
    def next(): Either[Problems, Option[Vector[Byte]]]

  trait Output extends SharedCapability:
    def write(bytes: Vector[Byte]): Either[Problems, Unit]

  trait Source extends SharedCapability:
    def entries: Vector[(Contribution.Owner, Entry)]
    def metadata(scope: Scope): Either[Problems, Metadata]
    def page(entry: Entry.Name, scope: Scope, after: Option[Cursor], size: PageSize): Either[Problems, Page]
    def checked(entry: Entry, payload: Payload, line: File.Lines): Either[Problems, References]
    def consistent(scope: Scope, metadata: Metadata, files: Vector[File]): Either[Problems, Unit]
    def blob[A](blob: Blob)(work: (Input^ -> Either[Problems, A])^): Either[Problems, A]

  trait Archives extends SharedCapability:
    def write(scope: Scope, output: Output^): Either[Problems, Manifest]
    def verify(input: Input^): Either[Problems, Verified]
    def upload(input: Input^): Either[Problems, Upload]
    def create(scope: Scope): Either[Problems, Export]
    def describe(digest: Digest): Either[Problems, Export]
    def download[A](digest: Digest)(work: (Input^ -> Either[Problems, A])^): Either[Problems, A]

  trait Codec:
    def manifest(manifest: Manifest): Vector[Byte]
    def manifest(bytes: Vector[Byte]): Either[Problems, Manifest]
    def compatibility(manifest: Manifest, server: Schema.Version): Vector[Problems]
    def stamped(entry: Entry, payload: Payload, line: File.Lines): Either[Problems, Payload]
    def checked(entry: Entry, payload: Payload, line: File.Lines): Either[Problems, Unit]
    def bytes(payload: Payload): Vector[Byte]
    def sha256(bytes: Vector[Byte]): Digest
    def contentId(metadata: Metadata, scope: Scope, files: Vector[File], blobs: Vector[Blob]): Id[Bundle]
    def blobPath(digest: Digest): Entry.Name
    def blobDigest(path: Entry.Name): Option[Digest]

  trait Manifests:
    def encoded(manifest: Manifest): Payload
    def decoded(payload: Payload): Either[Problems, Manifest]

  enum Refused extends Problem derives CanEqual:
    case MissingBinding(owner: Contribution.Owner, entry: Entry.Name)
    case UnexpectedEntry(entry: Entry.Name)
    case DuplicateEntry(entry: Entry.Name)
    case MissingEntry(entry: Entry.Name)
    case InvalidPath(entry: Entry.Name)
    case Checksum(entry: Entry.Name)
    case InvalidRecord(entry: Entry.Name, line: File.Lines)
    case MissingBlob(digest: Digest)
    case UnusedBlob(digest: Digest)
    case DuplicateRecord(entry: Entry.Name)
    case DanglingRecord(entry: Entry.Name)
    case Orphan(entry: Entry.Name)
    case InvalidManifest, InvalidHeader, InvalidCompression, Truncated, SizeExceeded, ManifestFirst, ConcurrentSnapshot,
      InvalidPage, Closed
    case UnknownFormat(format: Format)
    case NewerFormat(version: Version)
    case InvalidSchema(version: Schema.Version)
    case NewerSchema(version: Schema.Version)

    def outcome: Outcome = this match
      case MissingBinding(_, _) => Outcome.Unavailable
      case ConcurrentSnapshot   => Outcome.Conflict
      case InvalidPage          => Outcome.Fault
      case Closed               => Outcome.Unavailable
      case Orphan(_)            => Outcome.Unavailable
      case UnexpectedEntry(_) | DuplicateEntry(_) | MissingEntry(_) | InvalidPath(_) | Checksum(_) |
          InvalidRecord(_, _) | MissingBlob(_) | UnusedBlob(_) | DuplicateRecord(_) | DanglingRecord(_) |
          InvalidManifest | InvalidHeader | InvalidCompression | Truncated | SizeExceeded | ManifestFirst |
          UnknownFormat(_) | NewerFormat(_) | InvalidSchema(_) | NewerSchema(_) =>
        Outcome.Refused

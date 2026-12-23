package com.histmersion
package util.data.backup

import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.{Newtype, Refusal}
import util.data.diagnostics.Figure
import util.database.Schema
import util.storage.{Key, Location, Root}

import io.github.iltotore.iron.constraint.any.{Not, Pure}
import io.github.iltotore.iron.constraint.numeric.Negative
import io.github.iltotore.iron.constraint.string.Match

import java.time.{Clock, Duration, Instant, ZoneOffset}
import java.time.format.DateTimeFormatter
import java.util.Locale

import scala.caps.SharedCapability
import scala.util.Try

object Backup:
  trait Activity extends SharedCapability:
    def start(now: Time, keep: Keep, waitForRequest: Duration)(using Granted.SettingsWrite): Either[Problems, Status]
    def status()(using Granted.SettingsRead): Option[Status]

  final case class Settings(
      directory: Root,
      tools: Root,
      timeout: Duration,
      waitForRequest: Duration,
      keep: Keep,
      drain: Duration,
      restore: Restore.Settings
  )
  final case class Share(stores: Vector[Location], guarded: Vector[Share.Guarded], rowsLeftOut: Vector[Schema.Table])
      derives CanEqual
  object Share:
    final case class Guarded(table: Schema.Table, noun: Figure.Noun) derives CanEqual
    def none: Share = Share(Vector.empty, Vector.empty, Vector.empty)

  type Time = Time.T
  object Time extends Newtype[Instant, Pure]:
    def now(clock: Clock): Time = carry(clock.instant())
    private[backup] def at(instant: Instant): Time = carry(instant)
    private[backup] def instant(time: Time): Instant = unwrap(time)
    private[backup] def parsed(text: String, formatter: DateTimeFormatter): Option[Time] =
      Try(Instant.from(formatter.parse(text))).toOption.map(carry)

  type File = File.T
  object File extends Newtype[String, Match["[A-Za-z0-9][A-Za-z0-9._-]{0,122}\\.dump"]]:
    def from(raw: Raw): Either[Refusal[File], File] = refine(Raw.text(raw).trim)
    def fromKey(key: Key): Option[File] = lift.parsed(key).toOption
    def key(file: File): Key =
      Key.lift.parsed(file).fold(refusal => throw IllegalStateException(refusal.toString), identity)
    def at(now: Time, sequence: Sequence): File =
      val stamp = DateTimeFormatter
        .ofPattern("uuuuMMdd'T'HHmmss'Z'", Locale.ROOT)
        .withZone(ZoneOffset.UTC)
        .format(Time.instant(now))
      val suffix = Sequence.suffix(sequence)
      refine(s"histmersion-$stamp$suffix.dump")
        .fold(refusal => throw IllegalArgumentException(refusal.toString), identity)
    def pending(file: File): Key =
      Key.lift
        .parsed(Raw.of(unwrap(file) + ".part"))
        .fold(refusal => throw IllegalStateException(refusal.toString), identity)
    def written(file: File): Option[(Time, BigInt)] =
      val pattern = "histmersion-(\\d{8}T\\d{6}Z)(?:-(\\d+))?\\.dump".r
      unwrap(file) match
        case pattern(stamp, suffix) =>
          val formatter = DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss'Z'", Locale.ROOT).withZone(ZoneOffset.UTC)
          Option(stamp).flatMap(Time.parsed(_, formatter)).map(_ -> Option(suffix).fold(BigInt(1))(BigInt(_)))
        case _ => None
    def taken(file: File, modified: Time): Time =
      written(file)
        .orElse(refine(unwrap(file).stripPrefix(pinPrefix)).toOption.flatMap(written))
        .fold(modified)(_._1)
    private val pinPrefix = "pinned-"
    def pinned(file: File): Either[Refusal[File], File] =
      if unwrap(file).startsWith(pinPrefix) then Right(file) else refine(pinPrefix + unwrap(file))

  type Raw = Raw.T
  object Raw extends Newtype[String, Pure]:
    private[backup] def text(raw: Raw): String = unwrap(raw)
    private[backup] def of(text: String): Raw = carry(text)

  type Sequence = Sequence.T
  object Sequence extends Newtype[Int, Not[Negative]]:
    def first: Sequence = Sequence(0)
    def next(sequence: Sequence): Either[Refusal[Sequence], Sequence] = refine(unwrap(sequence) + 1)
    private[backup] def suffix(sequence: Sequence): String =
      if unwrap(sequence) == 0 then "" else s"-${(unwrap(sequence).toLong + 1L).toString}"

  type Keep = Keep.T
  object Keep extends Newtype[Int, Pure]:
    def every: Keep = Keep(0)
    def prune(files: Vector[File], keep: Keep): Vector[File] =
      if unwrap(keep) <= 0 then Vector.empty
      else
        files
          .flatMap(file => File.written(file).map(rank => file -> rank))
          .sortBy((file, rank) => (rank._1, rank._2, file))
          .reverse
          .drop(unwrap(keep))
          .reverse
          .map(_._1)

  type Bytes = Bytes.T
  object Bytes extends Newtype[Long, Not[Negative]]:
    def total(sizes: Vector[Bytes]): Bytes =
      refine(sizes.foldLeft(0L)((sum, size) => sum + unwrap(size))).getOrElse(Bytes(0L))
  type Digest = Digest.T
  object Digest extends Newtype[String, Match["[a-f0-9]{64}"]]

  type Elapsed = Elapsed.T
  object Elapsed extends Newtype[Long, Pure]:
    private[data] def of(period: Duration): Elapsed = carry(period.toMillis)

  final case class Info(file: File, bytes: Bytes, createdAt: Time) derives CanEqual
  object Info:
    def newest(found: Vector[Info]): Vector[Info] =
      found.sortBy(info => (info.createdAt, File.written(info.file).fold(BigInt(0))(_._2), info.file)).reverse

  final case class Result(
      file: File,
      bytes: Bytes,
      sha256: Digest,
      duration: Elapsed,
      pruned: Vector[File],
      pruningProblems: Vector[Problems]
  ) derives CanEqual

  enum Status:
    case Running(file: File, since: Time)
    case Done(result: Result)
    case Failed(file: File, duration: Elapsed, problems: Problems)

  enum Refused extends Problem derives CanEqual:
    case Busy
    case Interrupted
    case InvalidFile
    case Missing(file: File)
    case InvalidArchive(file: File)
    def outcome: Outcome = this match
      case Busy              => Outcome.Conflict
      case Interrupted       => Outcome.Unavailable
      case InvalidFile       => Outcome.Usage
      case Missing(_)        => Outcome.NotFound
      case InvalidArchive(_) => Outcome.Refused

  trait Archives extends SharedCapability:
    def prepare(now: Time, keep: Keep): Either[Problems, Prepared^]
    def create(now: Time, keep: Keep): Either[Problems, Result] = prepare(now, keep).flatMap(_.run())
    def list(): Either[Problems, Vector[Info]]
    def download(file: File): Either[Problems, Download^]

  trait Download extends SharedCapability:
    def next(): Either[Problems, Option[Vector[Byte]]]

  trait Prepared extends SharedCapability:
    def file: File
    def elapsed: Elapsed
    def cancel(): Unit = ()
    def run(): Either[Problems, Result]

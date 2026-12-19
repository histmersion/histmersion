package com.histmersion
package domain.automation.models

import kernel.Newtype
import util.process.{Run, Tool}
import util.storage.Key

import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, Duration, Instant}

final case class CodexRetention(
    keep: CodexRetention.Days,
    vacuum: CodexRetention.Vacuum,
    every: CodexRetention.Hours,
    sqlite: Tool,
    limits: Run.Limits
):
  private[models] def stale(
      transcripts: Vector[CodexRetention.Transcript],
      now: CodexRetention.Moment
  ): Vector[CodexRetention.Transcript] =
    CodexRetention.Days
      .cutoff(keep, now)
      .fold(Vector.empty[CodexRetention.Transcript])(cutoff =>
        transcripts
          .filter(transcript =>
            CodexRetention.inSessions(transcript.key) &&
              CodexRetention.Moment.before(earlier = transcript.modified, later = cutoff)
          )
          .sortBy(_.modified)
      )

  private[models] def due(last: Option[CodexRetention.Moment], now: CodexRetention.Moment): Boolean =
    CodexRetention.Hours
      .period(every)
      .exists(period =>
        last.forall(before =>
          !CodexRetention.Moment.before(earlier = now, later = CodexRetention.Moment.after(before, period))
        )
      )

  private[models] def vacuumed(names: Vector[Key]): Vector[Key] = vacuum match
    case CodexRetention.Vacuum.On  => names.filter(CodexRetention.Name.sqlite).sorted
    case CodexRetention.Vacuum.Off => Vector.empty

object CodexRetention:
  private[models] def sessionFolders: Vector[Key] = Vector(Key("sessions"), Key("archived_sessions"))

  private[models] def inSessions(key: Key): Boolean =
    key.segments.size >= 2 && key.segments.headOption.exists(sessionFolders.contains)

  type Moment = Moment.T
  object Moment extends Newtype[Instant, Pure]:
    def now(clock: Clock): Moment = carry(clock.instant())
    private[models] def of(instant: Instant): Moment = carry(instant)
    private[models] def before(earlier: Moment, later: Moment): Boolean = unwrap(earlier).isBefore(unwrap(later))
    private[models] def after(moment: Moment, period: Duration): Moment = carry(unwrap(moment).plus(period))

  type Days = Days.T
  object Days extends Newtype[Int, Pure]:
    private[models] def cutoff(days: Days, now: Moment): Option[Moment] =
      Option.when(unwrap(days) > 0)(Moment.after(now, Duration.ofDays(-unwrap(days).toLong)))

  type Hours = Hours.T
  object Hours extends Newtype[Int, Pure]:
    private[models] def period(hours: Hours): Option[Duration] =
      Option.when(unwrap(hours) > 0)(Duration.ofHours(unwrap(hours).toLong))

  enum Vacuum derives CanEqual:
    case On, Off

  type Bytes = Bytes.T
  object Bytes extends Newtype[Long, Pure]:
    def total(sizes: Vector[Bytes]): Bytes = carry(sizes.foldLeft(0L)((sum, size) => sum + unwrap(size)))
    extension (bytes: Bytes) private[models] def words: String = s"${unwrap(bytes)} bytes"

  final case class Transcript(key: Key, size: Bytes, modified: Moment)

  final case class Vacuumed(file: Key, before: Bytes, after: Bytes)

  enum Failure derives CanEqual:
    case Undeleted(transcript: Key)
    case Unvacuumed(file: Key)

    private[models] def words: String = this match
      case Undeleted(transcript) => s"could not delete ${Name.words(transcript)}"
      case Unvacuumed(file)      => s"could not vacuum ${Name.words(file)}"

  enum Skip derives CanEqual:
    case Absent, Busy

    private[models] def words: String = this match
      case Absent => "no Codex home yet"
      case Busy   => "a Codex run is using the home"

  type Summary = Summary.T
  object Summary extends Newtype[String, Pure]:
    private[models] def of(text: String): Summary = carry(text)

  enum Pass derives CanEqual:
    case Skipped(why: Skip)
    case Done(deleted: Vector[Transcript], vacuumed: Vector[Vacuumed], failures: Vector[Failure])

    def summary: Summary = this match
      case Skipped(why)                      => Summary.of(why.words)
      case Done(deleted, vacuumed, failures) =>
        val files = vacuumed.map(done => s"${Name.words(done.file)} ${done.before.words} → ${done.after.words}")
        val transcripts = if deleted.size == 1 then "transcript" else "transcripts"
        Summary.of(
          (Vector(s"${deleted.size} $transcripts deleted (${Bytes.total(deleted.map(_.size)).words})") ++
            Option.when(files.nonEmpty)(s"vacuumed ${files.mkString(", ")}") ++ failures.map(_.words))
            .mkString("; ")
        )

  private object Name extends Newtype[String, Pure]:
    private[models] def words(key: Key): String = unwrap(lift.carried(key))
    private[models] def sqlite(key: Key): Boolean =
      key.segments.size == 1 && unwrap(lift.carried(key)).endsWith(".sqlite")

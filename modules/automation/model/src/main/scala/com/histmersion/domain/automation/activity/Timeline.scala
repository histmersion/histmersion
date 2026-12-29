package com.histmersion
package domain.automation.activity

import domain.automation.subjects.Goal
import domain.kernel.entity.Id
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Clock, Duration, Instant, LocalDate, ZoneOffset}
import java.time.temporal.ChronoUnit
import java.util.{Locale, UUID}

import scala.annotation.tailrec
import scala.util.Try

final case class Timeline[A](entries: Vector[Timeline.Entry[A]], next: Option[Timeline.Cursor])

object Timeline:
  enum Kind(val wire: Kind.Wire) derives CanEqual:
    case Run extends Kind(Kind.Wire("run"))
    case Job extends Kind(Kind.Wire("job"))
    case Log extends Kind(Kind.Wire("log"))
    case Decision extends Kind(Kind.Wire("decision"))

  object Kind:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]:
      private[activity] def textOf(wire: Wire): String = unwrap(wire)

    private[activity] def prefix(kind: Kind): String = Wire.textOf(kind.wire) + ":"

  enum Writer(val wire: Writer.Wire) derives CanEqual:
    case Agent extends Writer(Writer.Wire("agent"))
    case Job extends Writer(Writer.Wire("job"))

  object Writer:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]

  enum Phase derives CanEqual:
    case Running, Failed, Quiet

  enum Show(val wire: Show.Wire) derives CanEqual:
    case Everything extends Show(Show.Wire("all"))
    case Running extends Show(Show.Wire("running"))
    case Agents extends Show(Show.Wire("agents"))
    case Jobs extends Show(Show.Wire("jobs"))
    case Yours extends Show(Show.Wire("yours"))
    case Problems extends Show(Show.Wire("problems"))

    def kinds: Set[Kind] = this match
      case Everything => Kind.values.toSet
      case Running    => Set(Kind.Run, Kind.Job)
      case Agents     => Set(Kind.Run, Kind.Log)
      case Jobs       => Set(Kind.Job, Kind.Log)
      case Yours      => Set(Kind.Decision)
      case Problems   => Set(Kind.Run, Kind.Job)

    def phase: Option[Phase] = this match
      case Running                            => Some(Phase.Running)
      case Problems                           => Some(Phase.Failed)
      case Everything | Agents | Jobs | Yours => None

    def writer: Option[Writer] = this match
      case Agents                                  => Some(Writer.Agent)
      case Jobs                                    => Some(Writer.Job)
      case Everything | Running | Yours | Problems => None

    private[activity] def admits[A](entry: Entry[A]): Boolean =
      kinds.contains(entry.kind) && phase.forall(_ == entry.phase) &&
        (entry.kind != Kind.Log || writer.forall(wanted => entry.writer.contains(wanted)))

  object Show:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]:
      private[Show] def folded(wire: Wire): Wire = carry(unwrap(wire).trim.toLowerCase(Locale.ROOT))
      private[Show] def blank(wire: Wire): Boolean = unwrap(wire).trim.isEmpty

    def parsed(wire: Wire): Option[Show] =
      if Wire.blank(wire) then Some(Everything) else values.find(_.wire == Wire.folded(wire))

  type At = At.T
  object At extends Newtype[Instant, Pure]:
    def now(clock: Clock): At = carry(clock.instant())
    def weekBefore(at: At): At = carry(unwrap(at).minus(Duration.ofDays(7)))
    private[activity] def of(instant: Instant): At = carry(instant)
    private[activity] def instantOf(at: At): Instant = unwrap(at)

  type Key = Key.T
  object Key extends Newtype[String, Pure]:
    def of(kind: Kind, id: Name): Key = carry(Kind.prefix(kind) + Name.textOf(id))
    private[activity] def textOf(key: Key): String = unwrap(key)
    private[activity] def read(text: String): Key = carry(text)
    private[activity] def kindOf(key: Key): Option[Kind] =
      Kind.values.find(kind => unwrap(key).startsWith(Kind.prefix(kind)))
    private[activity] def uuidOf(key: Key): Option[UUID] =
      Try(UUID.fromString(unwrap(key).dropWhile(_ != ':').drop(1))).toOption

  type Name = Name.T
  object Name extends Newtype[String, Pure]:
    private[activity] def textOf(name: Name): String = unwrap(name)

  type Since = Since.T
  object Since extends Newtype[String, Pure]:
    private val relative = "([0-9]+)([dhm])".r

    def bound(since: Since, now: At): Option[Option[At]] =
      val raw = unwrap(since).trim
      if raw.isEmpty then Some(None)
      else
        val instant = raw.toLowerCase(Locale.ROOT) match
          case relative(number: String, unit: String) =>
            val step = unit match
              case "d" => ChronoUnit.DAYS
              case "h" => ChronoUnit.HOURS
              case _   => ChronoUnit.MINUTES
            Try(At.instantOf(now).minus(number.toLong, step)).toOption
          case _ =>
            Try(Instant.parse(raw)).toOption
              .orElse(Try(LocalDate.parse(raw).atStartOfDay(ZoneOffset.UTC).toInstant).toOption)
        instant.map(found => Some(At.of(found)))

  final case class Entry[A](
      key: Key,
      kind: Kind,
      at: At,
      phase: Phase,
      goal: Option[Goal.Slug],
      writer: Option[Writer],
      shown: A
  )

  object Entry:
    def newestFirst[A]: Ordering[Entry[A]] =
      Ordering
        .by[Entry[A], Instant](entry => At.instantOf(entry.at))
        .orElse(Ordering.by[Entry[A], String](entry => Key.textOf(entry.key)))
        .reverse

  final case class Cursor(at: At, key: Key) derives CanEqual:
    private[activity] def precedes[A](entry: Entry[A]): Boolean =
      val time = At.instantOf(entry.at).compareTo(At.instantOf(at))
      time < 0 || (time == 0 && Key.textOf(entry.key) < Key.textOf(key))

    def anchor[E](kind: Kind): Option[Anchor[E]] =
      Key
        .kindOf(key)
        .flatMap(own =>
          if own == kind then Key.uuidOf(key).map(uuid => Anchor(at, Id.of[E](uuid)))
          else if Kind.prefix(own) < Kind.prefix(kind) then Some(Anchor(at, Id.of[E](UUID(0L, 0L))))
          else Some(Anchor(at, Id.of[E](UUID(-1L, -1L))))
        )

  object Cursor:
    def of[A](entry: Entry[A]): Cursor = Cursor(entry.at, entry.key)

    type Text = Text.T
    object Text extends Newtype[String, Pure]:
      def of(cursor: Cursor): Text = carry(At.instantOf(cursor.at).toString + "~" + Key.textOf(cursor.key))

      extension (text: Text)
        def read: Option[Option[Cursor]] =
          val raw = unwrap(text).trim
          if raw.isEmpty then Some(None)
          else
            raw.split("~", 2) match
              case Array(at, key) if Key.kindOf(Key.read(key)).nonEmpty =>
                Try(Instant.parse(at)).toOption.map(instant => Some(Cursor(At.of(instant), Key.read(key))))
              case _ => None

  final case class Anchor[E](at: At, id: Id[E])

  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]:
    private[activity] def rowsOf(limit: Limit): Int = unwrap(limit)
    private[activity] def between(asked: Limit, most: Limit): Limit = carry(
      unwrap(asked).max(1).min(unwrap(most).max(1))
    )
    extension (limit: Limit) def andOne: Limit = carry(unwrap(limit) + 1)

  final case class Limits(standard: Limit, most: Limit) derives CanEqual:
    def clamped(asked: Option[Limit]): Limit = Limit.between(asked = asked.getOrElse(standard), most = most)

  enum Remainder derives CanEqual:
    case Exhausted, Possible

  final case class Query(show: Show, since: Option[At], goal: Option[Goal.Slug], limit: Limit, before: Option[Cursor])
      derives CanEqual:
    private[activity] def admits[A](entry: Entry[A]): Boolean =
      show.admits(entry) && goal.forall(wanted => entry.goal.contains(wanted)) &&
        since.forall(from => !At.instantOf(entry.at).isBefore(At.instantOf(from))) &&
        before.forall(_.precedes(entry))

    def page[A](candidates: Vector[Entry[A]], unread: Remainder): Timeline[A] =
      val kept = candidates.filter(admits).sorted(using Entry.newestFirst[A])
      val (rows, rest) = kept.splitAt(Limit.rowsOf(limit))
      val further = rest.nonEmpty || (unread == Remainder.Possible && rows.size == Limit.rowsOf(limit))
      Timeline(rows, if further then rows.lastOption.map(Cursor.of) else None)

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[activity] def of(value: Int): Count = carry(value)
    private[activity] def sum(one: Count, other: Count): Count = carry(unwrap(one) + unwrap(other))

  final case class Counts(running: Count, problemsWeek: Count) derives CanEqual:
    def adding(going: Count): Counts =
      Counts(running = Count.sum(one = running, other = going), problemsWeek = problemsWeek)

  object Counts:
    def of[A](entries: Vector[Entry[A]], weekAgo: At): Counts =
      @tailrec def loop(rest: List[Entry[A]], running: Int, failed: Int): Counts = rest match
        case entry :: tail =>
          val going = entry.phase == Phase.Running
          val recent = entry.phase == Phase.Failed && !At.instantOf(entry.at).isBefore(At.instantOf(weekAgo))
          loop(tail, running = running + (if going then 1 else 0), failed = failed + (if recent then 1 else 0))
        case Nil => Counts(running = Count.of(running), problemsWeek = Count.of(failed))
      loop(entries.filter(entry => entry.kind == Kind.Run || entry.kind == Kind.Job).toList, running = 0, failed = 0)

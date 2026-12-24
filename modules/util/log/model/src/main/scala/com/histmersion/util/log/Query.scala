package com.histmersion
package util.log

import domain.kernel.entity.Id
import kernel.Newtype
import util.log.LogService.Event
import util.log.LogService.Event.Page

import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Duration, Instant, LocalDate, ZoneOffset}
import java.util.{Locale, UUID}

import scala.util.Try

final case class Query(
    trace: Option[Id[Trace]],
    label: Option[Trace.Label],
    subjects: Vector[Event.Subject],
    kind: Option[Event.Kind],
    since: Option[Event.At],
    until: Option[Event.At],
    limit: Query.Limit,
    before: Option[Query.Cursor],
    store: Query.Store
) derives CanEqual:
  private[log] def admits(event: Event): Boolean =
    trace.forall(_ == event.trace.id) &&
      label.forall(wanted => event.trace.label.contains(wanted)) &&
      subjects.forall(event.subjects.contains) &&
      kind.forall(_ == event.kind) &&
      since.forall(start => !event.at.isBefore(start)) &&
      until.forall(end => !event.at.isAfter(end)) &&
      before.forall(_.precedes(event))

  private[log] def mayHold(day: Event.Day): Boolean =
    val text = Event.Day.textOf(day)
    since.forall(start => text >= Event.Day.textOf(start.day)) &&
    until.forall(end => text <= Event.Day.textOf(end.day)) &&
    before.forall(cursor => text <= Event.Day.textOf(cursor.at.day))

  def page(events: Vector[Event], origin: Page.Origin): Page =
    val kept = events.filter(admits).sorted(using Query.newestFirst)
    val (rows, rest) = kept.splitAt(Query.Limit.rowsOf(limit))
    Page(
      events = rows,
      next = if rest.isEmpty then None else rows.lastOption.map(Query.Cursor.of),
      origin = origin
    )

object Query:
  enum Store derives CanEqual:
    case Database, File

  enum Edge derives CanEqual:
    case Start, End

  def newestFirst: Ordering[Event] = Ordering.by[Event, (Event.At, Id[Event])](event => (event.at, event.id)).reverse

  def ofTrace(trace: Id[Trace], limit: Limit): Query =
    Query(
      trace = Some(trace),
      label = None,
      subjects = Vector.empty,
      kind = None,
      since = None,
      until = None,
      limit = limit,
      before = None,
      store = Store.Database
    )

  def ofSubject(subject: Event.Subject, limit: Limit): Query =
    Query(
      trace = None,
      label = None,
      subjects = Vector(subject),
      kind = None,
      since = None,
      until = None,
      limit = limit,
      before = None,
      store = Store.Database
    )

  final case class Cursor(at: Event.At, id: Id[Event]) derives CanEqual:
    private[log] def precedes(event: Event): Boolean =
      event.at.isBefore(at) || (event.at == at && summon[Ordering[Id[Event]]].lt(event.id, id))

  object Cursor:
    def of(event: Event): Cursor = Cursor(at = event.at, id = event.id)

  type CursorText = CursorText.T
  object CursorText extends Newtype[String, Pure]:
    private val uuid = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}".r

    extension (text: CursorText)
      def present: Option[CursorText] =
        val trimmed = unwrap(text).trim
        Option.when(trimmed.nonEmpty)(carry(trimmed))

      def read: Option[Cursor] = unwrap(text).trim.split("~", 2) match
        case Array(at, id) if uuid.matches(id) =>
          Try(Instant.parse(at)).toOption.map(instant =>
            Cursor(at = Event.At.lifted(instant), id = Id.of[Event](UUID.fromString(id)))
          )
        case _ => None

  final case class Limits(standard: Limit, most: Limit) derives CanEqual:
    def clamped(asked: Option[Limit]): Limit = Limit.between(asked = asked.getOrElse(standard), most = most)

  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]:
    private[log] def between(asked: Limit, most: Limit): Limit = carry(unwrap(asked).max(1).min(unwrap(most).max(1)))
    def one: Limit = carry(1)
    private[log] def of(rows: Int): Limit = carry(rows)
    private[log] def rowsOf(limit: Limit): Int = unwrap(limit)

    extension (limit: Limit) def andOne: Limit = carry(unwrap(limit) + 1)

  type KindName = KindName.T
  object KindName extends Newtype[String, Pure]:
    extension (name: KindName)
      def present: Option[KindName] =
        val trimmed = unwrap(name).trim
        Option.when(trimmed.nonEmpty)(carry(trimmed))

      def kind: Option[Event.Kind] = Event.Kind.values.find(_.toString.equalsIgnoreCase(unwrap(name).trim))

  type StoreName = StoreName.T
  object StoreName extends Newtype[String, Pure]:
    extension (name: StoreName)
      def present: Option[StoreName] =
        val trimmed = unwrap(name).trim
        Option.when(trimmed.nonEmpty)(carry(trimmed))

      def store: Option[Store] = Store.values.find(_.toString.equalsIgnoreCase(unwrap(name).trim))

  type TraceText = TraceText.T
  object TraceText extends Newtype[String, Pure]:
    private val uuid = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}".r

    extension (text: TraceText)
      def present: Option[TraceText] =
        val trimmed = unwrap(text).trim
        Option.when(trimmed.nonEmpty)(carry(trimmed))

      def read: Option[Id[Trace]] =
        val lower = unwrap(text).trim.toLowerCase(Locale.ROOT)
        Option.when(uuid.matches(lower))(Id.of[Trace](UUID.fromString(lower)))

  type Bound = Bound.T
  object Bound extends Newtype[String, Pure]:
    private val ago = """\d{1,6}[dhm]""".r
    private val date = """\d{4}-\d{2}-\d{2}""".r

    extension (bound: Bound)
      def present: Option[Bound] =
        val trimmed = unwrap(bound).trim
        Option.when(trimmed.nonEmpty)(carry(trimmed))

      def read(now: Event.At, edge: Edge): Option[Event.At] =
        val written = unwrap(bound).trim.toLowerCase(Locale.ROOT)
        if ago.matches(written) then
          val count = written.takeWhile(_.isDigit).toLong
          val span = written.last match
            case 'd' => Duration.ofDays(count)
            case 'h' => Duration.ofHours(count)
            case _   => Duration.ofMinutes(count)
          Some(Event.At.lifted(Event.At.instantOf(now).minus(span)))
        else if date.matches(written) then
          Try(LocalDate.parse(written)).toOption.map { parsed =>
            val first = edge match
              case Edge.Start => parsed
              case Edge.End   => parsed.plusDays(1)
            Event.At.lifted(first.atStartOfDay(ZoneOffset.UTC).toInstant)
          }
        else Try(Instant.parse(unwrap(bound).trim)).toOption.map(Event.At.lifted)

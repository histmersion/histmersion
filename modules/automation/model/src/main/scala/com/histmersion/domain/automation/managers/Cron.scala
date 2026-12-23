package com.histmersion
package domain.automation.managers

import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Duration, Instant, LocalDate, ZoneOffset}
import java.time.temporal.ChronoUnit
import java.util.Locale

final class Cron private (
    val text: Cron.Text,
    minutes: Vector[Int],
    hours: Vector[Int],
    days: Set[Int],
    months: Set[Int],
    weekdays: Set[Int],
    everyDay: Boolean,
    everyWeekday: Boolean
):
  private def fires(day: LocalDate): Boolean =
    val ofMonth = days.contains(day.getDayOfMonth)
    val ofWeek = weekdays.contains(day.getDayOfWeek.getValue % 7)
    months.contains(day.getMonthValue) && {
      if everyDay && everyWeekday then true
      else if everyDay then ofWeek
      else if everyWeekday then ofMonth
      else ofMonth || ofWeek
    }

  def next(after: Cron.Time): Option[Cron.Time] = following(Cron.Time.instant(after)).map(Cron.Time.at)

  def shortestGap(from: Cron.Time): Option[Duration] =
    val times = Iterator
      .iterate(following(Cron.Time.instant(from)))(_.flatMap(following))
      .takeWhile(_.isDefined)
      .flatten
      .take(Cron.sampled)
      .toVector
    times.zip(times.drop(1)).map((one, other) => Duration.between(one, other)).minOption

  private def following(after: Instant): Option[Instant] =
    val start = after.truncatedTo(ChronoUnit.MINUTES).plus(1, ChronoUnit.MINUTES).atOffset(ZoneOffset.UTC)
    val first = start.toLocalDate
    Iterator
      .range(0, Cron.horizonDays)
      .map(offset => first.plusDays(offset.toLong))
      .filter(fires)
      .flatMap { day =>
        val today = day.isEqual(first)
        hours.iterator.filter(hour => !today || hour >= start.getHour).flatMap { hour =>
          val thisHour = today && hour == start.getHour
          minutes.iterator
            .filter(minute => !thisHour || minute >= start.getMinute)
            .map(minute => day.atTime(hour, minute).toInstant(ZoneOffset.UTC))
        }
      }
      .nextOption()

object Cron:
  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    private[Cron] def written(text: Text): String = unwrap(text)
    private[Cron] def of(raw: String): Text = carry(raw)
    private[managers] def blank(text: Text): Boolean = unwrap(text).trim.isEmpty

  type Time = Time.T
  object Time extends Newtype[Instant, Pure]:
    private[Cron] def at(instant: Instant): Time = carry(instant)
    private[Cron] def instant(time: Time): Instant = unwrap(time)
    private[Cron] def later(time: Time, than: Time): Boolean = unwrap(time).isAfter(unwrap(than))

  type Token = Token.T
  object Token extends Newtype[String, Pure]:
    private[Cron] def of(raw: String): Token = carry(raw)

  type Bound = Bound.T
  object Bound extends Newtype[Int, Pure]:
    private[Cron] def of(raw: Int): Bound = carry(raw)

  enum Field(private[Cron] val low: Int, private[Cron] val high: Int) derives CanEqual:
    case Minute extends Field(0, 59)
    case Hour extends Field(0, 23)
    case DayOfMonth extends Field(1, 31)
    case Month extends Field(1, 12)
    case DayOfWeek extends Field(0, 7)

  enum Refused extends Problem derives CanEqual:
    case Fields(text: Text, macros: Vector[Text])
    case Syntax(text: Text)
    case OutOfRange(text: Text, field: Field, token: Token, low: Bound, high: Bound)
    case Step(text: Text, field: Field, token: Token)
    case Backwards(text: Text, field: Field, token: Token)
    case NeverFires(text: Text)
    case TooOften(text: Text, gap: Duration, least: Duration)

    def outcome: Outcome = Outcome.Usage

  private def horizonDays: Int = 4 * 366 + 1

  private def sampled: Int = 48

  private def macros: Vector[(String, String)] = Vector(
    "@daily" -> "0 0 * * *",
    "@hourly" -> "0 * * * *",
    "@midnight" -> "0 0 * * *",
    "@monthly" -> "0 0 1 * *",
    "@weekly" -> "0 0 * * 0"
  )

  private enum Span derives CanEqual:
    case Every
    case Single(number: String)
    case Between(from: String, to: String)

  final private case class Part(span: Span, step: Option[String]) derives CanEqual

  private def digits(token: String): Option[String] = Option.when(token.nonEmpty && token.forall(_.isDigit))(token)

  private def spanOf(token: String): Option[Span] =
    if token == "*" then Some(Span.Every)
    else
      token.split("-", -1).toList match
        case List(single)   => digits(single).map(Span.Single(_))
        case List(from, to) => digits(from).zip(digits(to)).map((low, high) => Span.Between(from = low, to = high))
        case _              => None

  private def partOf(token: String): Option[Part] =
    token.split("/", -1).toList match
      case List(spanned)       => spanOf(spanned).map(Part(_, None))
      case List(spanned, step) => spanOf(spanned).zip(digits(step)).map((span, every) => Part(span, Some(every)))
      case _                   => None

  private def syntax(expression: String): Option[List[List[Part]]] =
    val fields = expression.split("[ \\t]+").toList.filter(_.nonEmpty).map { field =>
      val parts = field.split(",", -1).toList.map(partOf)
      Option.when(parts.forall(_.isDefined))(parts.flatten)
    }
    Option.when(fields.forall(_.isDefined))(fields.flatten)

  def parse(text: Text): Either[Problems, Cron] =
    val trimmed = Text.written(text).trim
    val written = Text.of(trimmed)
    val expanded = macros.toMap.getOrElse(trimmed.toLowerCase(Locale.ROOT), trimmed)
    syntax(expanded) match
      case None                             => refused(Refused.Syntax(written))
      case Some(fields) if fields.size != 5 =>
        refused(Refused.Fields(written, macros.map((name, _) => Text.of(name))))
      case Some(fields) =>
        val read = fields.toVector.zip(Field.values.toVector).map((parts, field) => values(written, field, parts))
        read.collectFirst { case Left(problems) => problems } match
          case Some(problems) => Left(problems)
          case None           =>
            val sets = read.collect { case Right(set) => set }
            val cron = Cron(
              written,
              minutes = sets(0).toVector.sorted,
              hours = sets(1).toVector.sorted,
              days = sets(2),
              months = sets(3),
              weekdays = sets(4).map(_ % 7),
              everyDay = every(fields(2)),
              everyWeekday = every(fields(4))
            )
            if cron.following(Instant.EPOCH).isEmpty && cron.following(Instant.parse("2000-01-01T00:00:00Z")).isEmpty
            then refused(Refused.NeverFires(written))
            else Right(cron)

  def checked(text: Text, now: Time, least: Duration): Either[Problems, Cron] =
    parse(text).flatMap { cron =>
      cron.shortestGap(now).filter(_.compareTo(least) < 0) match
        case Some(gap) => refused(Refused.TooOften(cron.text, gap = gap, least = least))
        case None      => Right(cron)
    }

  private def refused[A](problem: Refused): Either[Problems, A] = Left(NonEmptyVector.one(problem))

  private def every(parts: List[Part]): Boolean = parts == List(Part(Span.Every, None))

  private def values(text: Text, field: Field, parts: List[Part]): Either[Problems, Set[Int]] =
    val each = parts.toVector.map(part => valuesOf(text, field, part))
    each.collectFirst { case Left(problems) => problems }.toLeft(each.collect { case Right(set) => set }.flatten.toSet)

  private def valuesOf(text: Text, field: Field, part: Part): Either[Problems, Set[Int]] =
    def number(raw: String): Either[Problems, Int] =
      raw.toIntOption
        .filter(found => found >= field.low && found <= field.high)
        .toRight(
          NonEmptyVector.one(
            Refused.OutOfRange(text, field, Token.of(raw), low = Bound.of(field.low), high = Bound.of(field.high))
          )
        )
    val step = part.step match
      case None      => Right(1)
      case Some(raw) =>
        raw.toIntOption.filter(_ > 0).toRight(NonEmptyVector.one(Refused.Step(text, field, Token.of(raw))))
    val bounds = part.span match
      case Span.Every          => Right((field.low, field.high))
      case Span.Single(single) =>
        number(single).map(found => (found, if part.step.isDefined then field.high else found))
      case Span.Between(from, to) =>
        for
          low <- number(from)
          high <- number(to)
          _ <- Either.cond(low <= high, (), NonEmptyVector.one(Refused.Backwards(text, field, Token.of(s"$from-$to"))))
        yield (low, high)
    for
      every <- step
      (low, high) <- bounds
    yield Range.inclusive(low, high, every).toSet

  enum Step derives CanEqual:
    case Idle
    case Schedule(next: Option[Time])
    case Fire(next: Option[Time])

  object Step:
    def at(state: Manager.State, cron: Option[Cron], nextTick: Option[Time], now: Time): Step =
      (state, cron) match
        case (Manager.State.Active, Some(firing)) =>
          nextTick match
            case None                                             => Step.Schedule(firing.next(now))
            case Some(due) if !Time.later(time = due, than = now) => Step.Fire(firing.next(now))
            case Some(_)                                          => Step.Idle
        case (Manager.State.Active, None) | (Manager.State.Paused | Manager.State.Stopped, _) => Step.Idle

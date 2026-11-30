package com.histmersion
package domain

import com.histmersion.util.problem.Problem
import com.histmersion.util.problem.Problem.{Count, Invalid, Raw}
import java.time.{Instant, LocalDate, ZoneOffset}
import java.time.temporal.ChronoUnit
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}
import com.histmersion.TwoCases

@movesTo(FeaturePlace.AutomationScheduler)
final case class Cron(
    text: Cron.Text,
    minutes: List[Cron.Minutes],
    hours: List[Cron.Hours],
    days: Set[Cron.Days],
    months: Set[Cron.Months],
    weekdays: Set[Cron.Weekdays],
    anyDay: Cron.AnyDay,
    anyWeekday: Cron.AnyWeekday
):

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def dayMatches(d: LocalDate): Boolean =
    val dom = days.contains(Cron.Days(d.getDayOfMonth))
    val dow = weekdays.contains(Cron.Weekdays(d.getDayOfWeek.getValue % 7))
    months.contains(Cron.Months(d.getMonthValue)) && {
      if anyDay.anyDay && anyWeekday.anyWeekday then true
      else if anyDay.anyDay then dow
      else if anyWeekday.anyWeekday then dom
      else dom || dow
    }

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def next(after: Instant): Option[Instant] =
    import com.histmersion.util.time.TimeEquality.dayEquality
    val start = after.truncatedTo(ChronoUnit.MINUTES).plus(1, ChronoUnit.MINUTES).atOffset(ZoneOffset.UTC)
    val day0 = start.toLocalDate
    Iterator
      .range(0, Cron.HorizonDays)
      .map(day0.plusDays(_))
      .filter(dayMatches)
      .flatMap { d =>
        val first = d == day0
        hours.iterator.filter(h => !first || h.value >= start.getHour).flatMap { h =>
          val sameHour = first && h.value == start.getHour
          minutes.iterator
            .filter(m => !sameHour || m.value >= start.getMinute)
            .map(m => d.atTime(h.value, m.value).toInstant(ZoneOffset.UTC))
        }
      }
      .nextOption()

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def shortestGapMinutes(from: Instant, n: Cron.SampleCount = Cron.SampleCount(48)): Option[Cron.GapMinutes] =
    val times = Iterator.iterate(next(from))(_.flatMap(next)).takeWhile(_.isDefined).map(_.get).take(n.value).toList
    times.zip(times.drop(1)).map((a, b) => ChronoUnit.MINUTES.between(a, b)).minOption.map(Cron.GapMinutes(_))

object Cron:
  type GapMinutes = GapMinutes.T
  object GapMinutes extends Newtype[Long, Pure]
  type SampleCount = SampleCount.T
  object SampleCount extends Newtype[Int, Pure]
  type Text = Text.T
  object Text extends Newtype[String, Pure]
  type Minutes = Minutes.T
  object Minutes extends Newtype[Int, Pure]
  type Hours = Hours.T
  object Hours extends Newtype[Int, Pure]
  type Days = Days.T
  object Days extends Newtype[Int, Pure]
  type Months = Months.T
  object Months extends Newtype[Int, Pure]
  type Weekdays = Weekdays.T
  object Weekdays extends Newtype[Int, Pure]
  enum AnyDay derives CanEqual:
    case AnyDay, SomeDays
  object AnyDay extends TwoCases[AnyDay]:
    extension (anyDay: AnyDay) def anyDay: Boolean = anyDay == AnyDay
  enum AnyWeekday derives CanEqual:
    case AnyWeekday, SomeWeekdays
  object AnyWeekday extends TwoCases[AnyWeekday]:
    extension (anyWeekday: AnyWeekday) def anyWeekday: Boolean = anyWeekday == AnyWeekday

  val HorizonDays = 4 * 366 + 1

  private val Shortcuts = Map(
    "@hourly" -> "0 * * * *",
    "@daily" -> "0 0 * * *",
    "@midnight" -> "0 0 * * *",
    "@weekly" -> "0 0 * * 0",
    "@monthly" -> "0 0 1 * *"
  )

  final private case class Field(part: Invalid.CronPart, min: Int, max: Int)
  private val Fields = List(
    Field(Invalid.CronPart.Minute, 0, 59),
    Field(Invalid.CronPart.Hour, 0, 23),
    Field(Invalid.CronPart.DayOfMonth, 1, 31),
    Field(Invalid.CronPart.Month, 1, 12),
    Field(Invalid.CronPart.DayOfWeek, 0, 7)
  )

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def field(raw: String, f: Field): Either[Invalid.CronFlaw, Set[Int]] =
    def num(s: String): Either[Invalid.CronFlaw, Int] =
      s.toIntOption
        .filter(n => n >= f.min && n <= f.max)
        .toRight(Invalid.CronFlaw.NotNumber(Raw(s), Count(f.min.toLong), Count(f.max.toLong)))
    val parts = raw.split(",", -1).toList
    val each = parts.map { part =>
      val (range, step) = part.split("/", -1).toList match
        case List(r)    => (r, Right(1))
        case List(r, s) => (r, s.toIntOption.filter(_ > 0).toRight(Invalid.CronFlaw.Step(Raw(s))))
        case _          => (part, Left(Invalid.CronFlaw.Slashes(Raw(part))))
      for
        st <- step
        bounds <- range match
          case "*"                  => Right((f.min, f.max))
          case r if r.contains("-") =>
            r.split("-", -1).toList match
              case List(a, b) =>
                for x <- num(a); y <- num(b); _ <- Either.cond(x <= y, (), Invalid.CronFlaw.Backwards(Raw(r)))
                yield (x, y)
              case _ => Left(Invalid.CronFlaw.NotRange(Raw(r)))
          case r => num(r).map(x => (x, if part.contains("/") then f.max else x))
      yield (bounds._1 to bounds._2 by st).toSet
    }
    each.collectFirst { case Left(m) => m } match
      case Some(m) => Left(m)
      case None    => Right(each.collect { case Right(v) => v }.flatten.toSet)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def parse(raw: Text): Either[Problem, Cron] =
    val t = Option(raw).map(_.value.trim).getOrElse("")
    val text = Text(t)
    val expr = Shortcuts.getOrElse(t.toLowerCase(java.util.Locale.ROOT), t)
    val parts = expr.split("\\s+").toList.filter(_.nonEmpty)
    if parts.size != 5 then
      Left(Invalid.Broken.here(Invalid.Rule.CronFields(Raw.of(text), Shortcuts.keys.toVector.sorted.map(Raw(_)))))
    else
      val parsed = parts.zip(Fields).map((p, f) => field(p, f).left.map(f.part -> _))
      parsed.collectFirst { case Left(m) => m } match
        case Some((part, flaw)) => Left(Invalid.Broken.here(Invalid.Rule.CronField(Raw.of(text), part, flaw)))
        case None               =>
          val v = parsed.collect { case Right(s) => s }
          val c = Cron(
            text,
            v(0).toList.sorted.map(Minutes(_)),
            v(1).toList.sorted.map(Hours(_)),
            v(2).map(Days(_)),
            v(3).map(Months(_)),
            v(4).map(x => Weekdays(x % 7)),
            anyDay = (if parts(2) == "*" then AnyDay.AnyDay else AnyDay.SomeDays),
            anyWeekday = (if parts(4) == "*" then AnyWeekday.AnyWeekday else AnyWeekday.SomeWeekdays)
          )
          if c.next(Instant.parse("2000-01-01T00:00:00Z")).isEmpty then
            Left(Invalid.Broken.here(Invalid.Rule.CronNeverFires(Raw.of(text))))
          else Right(c)

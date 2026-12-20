package com.histmersion
package domain.automation.models

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.time.{Duration, Instant, LocalDate, ZoneOffset}
import java.util.Locale

enum Window derives CanEqual:
  case Rolling(length: Window.Seconds)
  case Day
  case Month

  private[models] def counts(at: Spend.At, now: Spend.At): Boolean =
    !Spend.At.after(later = at, earlier = now) && Spend.At.before(earlier = now, later = frees(at))

  def frees(at: Spend.At): Spend.At = this match
    case Rolling(length) => Spend.At.later(at, Window.Seconds.count(length))
    case Day             => Spend.At.of(Window.midnight(Window.date(at).plusDays(1)))
    case Month           => Spend.At.of(Window.midnight(Window.date(at).withDayOfMonth(1).plusMonths(1)))

  private[models] def earliest(now: Spend.At): Spend.At = this match
    case Rolling(length) => Spend.At.later(now, -Window.Seconds.count(length))
    case Day             => Spend.At.of(Window.midnight(Window.date(now)))
    case Month           => Spend.At.of(Window.midnight(Window.date(now).withDayOfMonth(1)))

  def text: Window.Text = this match
    case Rolling(length) => Window.Text.rolling(Window.Seconds.count(length))
    case Day             => Window.Text("calendar day (UTC)")
    case Month           => Window.Text("calendar month (UTC)")

object Window:
  type Seconds = Seconds.T
  object Seconds extends Newtype[Long, Pure]:
    private[models] def count(seconds: Seconds): Long = unwrap(seconds)
    private[models] def of(count: Long): Seconds = carry(count)

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    private[models] def rolling(seconds: Long): Text =
      if seconds % day == 0 then carry(s"${seconds / day}d")
      else if seconds % hour == 0 then carry(s"${seconds / hour}h")
      else carry(s"${seconds / minute}m")

    def rolling(text: Text): Either[Misread, Window] =
      val written = unwrap(text).trim.toLowerCase(Locale.ROOT)
      val seconds = named(written).orElse(
        Option
          .when(written.length >= 2)(written.last)
          .flatMap(unitSeconds)
          .flatMap(unit => written.init.toLongOption.filter(_ > 0).filter(_ <= longest).map(_ * unit))
      )
      seconds match
        case None =>
          Left(
            Misread.Unreadable(
              Misread.What.Window,
              Misread.Text.of(written),
              Misread.Text.all("hour", "day", "week", "month", "5h", "7d")
            )
          )
        case Some(count) if count < minute || count > longest =>
          Left(
            Misread.OutOfRange(
              Misread.What.Window,
              Misread.Text.of(written),
              low = Some(Misread.Text.of("1m")),
              high = Some(Misread.Text.of("90d"))
            )
          )
        case Some(count) => Right(Rolling(Seconds.of(count)))

  private def minute: Long = Duration.ofMinutes(1).toSeconds
  private def hour: Long = Duration.ofHours(1).toSeconds
  private def day: Long = Duration.ofDays(1).toSeconds
  private def longest: Long = Duration.ofDays(90).toSeconds

  private def unitSeconds(unit: Char): Option[Long] = unit match
    case 'm' => Some(minute)
    case 'h' => Some(hour)
    case 'd' => Some(day)
    case 'w' => Some(Duration.ofDays(7).toSeconds)
    case _   => None

  private def named(word: String): Option[Long] = word match
    case "hour"  => Some(hour)
    case "day"   => Some(day)
    case "week"  => Some(Duration.ofDays(7).toSeconds)
    case "month" => Some(Duration.ofDays(30).toSeconds)
    case _       => None

  private def date(at: Spend.At): LocalDate = LocalDate.ofInstant(Spend.At.instant(at), ZoneOffset.UTC)

  private def midnight(date: LocalDate): Instant = date.atStartOfDay(ZoneOffset.UTC).toInstant

package com.histmersion
package kernel.boundary.db

import domain.kernel.time.{Period, Year}
import kernel.{Newtype, Refusal}
import kernel.verified.time.Int8Range

import com.augustnagro.magnum.DbCodec

import java.sql.{PreparedStatement, ResultSet, Types}

object PeriodDb:
  given int8range: DbCodec[Period] = Ranges()

  final private class Ranges extends DbCodec[Period]:
    def queryRepr: String = "?"
    def cols: IArray[Int] = IArray(Types.OTHER)

    def readSingle(row: ResultSet, position: Int): Period =
      readSingleOption(row, position).getOrElse(throw refused(row, position, "NULL where a period is required"))

    def readSingleOption(row: ResultSet, position: Int): Option[Period] =
      Option(row.getString(position)).map(text => parsed(row, position, text))

    def writeSingle(period: Period, statement: PreparedStatement, position: Int): Unit =
      statement.setObject(position, PeriodDb.text(period), Types.OTHER)

    private def parsed(row: ResultSet, position: Int, text: String): Period =
      PeriodDb.period(text).getOrElse {
        val reason = Refusal.Reason(s"$text is no bounded range of historical years")
        val refusal = Refusal[Period](Newtype.Name("Period"), reason)
        throw if PeriodDb.outsideHistory(text) then StoredRefusal.historicalAt(row, position, refusal)
        else StoredRefusal.at(row, position, refusal)
      }

    private def refused(row: ResultSet, position: Int, reason: String): StoredRefusal =
      StoredRefusal.at(row, position, Refusal[Period](Newtype.Name("Period"), Refusal.Reason(reason)))

  def outsideHistory(text: String): Boolean = text match
    case Bounded(lower, upper) => refusedStart(lower) || refusedEnd(upper)
    case OpenStart(upper)      => refusedEnd(upper)
    case OpenEnd(lower)        => refusedStart(lower)
    case _                     => false

  private def refusedStart(lower: String | Null): Boolean =
    lower.nn.toLongOption.exists(start => Year.lift.parse(start).isLeft)

  private def refusedEnd(upper: String | Null): Boolean =
    upper.nn.toLongOption.exists(bound => Year.lift.parse(Int8Range.endOf(bound)).isLeft)

  private def Bounded = """\[(-?\d+),(-?\d+)\)""".r

  def text(period: Period): String =
    s"[${Year.lift.raw(period.start)},${Int8Range.upperOf(Year.lift.raw(period.end))})"

  def period(text: String): Option[Period] =
    text match
      case Bounded(lower, upper) =>
        for
          lowerYear <- lower.nn.toLongOption
          upperYear <- upper.nn.toLongOption
          start <- Year.lift.parse(lowerYear).toOption
          end <- Year.lift.parse(Int8Range.endOf(upperYear)).toOption
          period <- Period.from(start = start, end = end).toOption
        yield period
      case _ => None

  private def OpenStart = """\(,(-?\d+)\)""".r
  private def OpenEnd = """\[(-?\d+),\)""".r

  def bounds(text: String): Option[(Option[Year], Option[Year])] = text match
    case "(,)"            => Some(None -> None)
    case OpenStart(upper) =>
      upper.nn.toLongOption.flatMap(n => Year.fromLong(Int8Range.endOf(n)).toOption).map(end => None -> Some(end))
    case OpenEnd(lower) =>
      lower.nn.toLongOption.flatMap(n => Year.fromLong(n).toOption).map(start => Some(start) -> None)
    case other => period(other).map(period => Some(period.start) -> Some(period.end))

  def text(start: Option[Year], end: Option[Year]): String =
    val lower = start.fold("")(year => Year.lift.raw(year).toString)
    val upper = end.fold("")(year => Int8Range.upperOf(Year.lift.raw(year)).toString)
    s"${if start.isDefined then "[" else "("}$lower,$upper)"

package com.histmersion
package domain.automation.models

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import scala.annotation.tailrec
import scala.util.Try

final case class Limit private (amount: Limit.Amount, measure: Measure, window: Window) derives CanEqual:
  def state(reserve: Allowance.Reserve, spends: Vector[Spend], now: Spend.At): Limit.State =
    val counted = spends.filter(spend => window.counts(at = spend.at, now = now)).sortBy(_.at)
    val cap = Limit.Amount.value(amount)
    val used = counted.iterator.map(_.amount(measure)).sum
    val kept = cap * Allowance.Reserve.percent(reserve) / 100
    val threshold = cap - kept
    val usable = used < threshold
    Limit.State(
      limit = this,
      used = used,
      remaining = (cap - used).max(0),
      reserve = kept,
      usable = if usable then Limit.Usable.Usable else Limit.Usable.Unusable,
      freesAt =
        if usable || threshold <= 0 then None
        else Limit.freedAt(counted, measure, window, left = used, threshold = threshold)
    )

object Limit:
  type Amount = Amount.T
  object Amount extends Newtype[BigDecimal, Pure]:
    private[models] def value(amount: Amount): BigDecimal = unwrap(amount)
    private[models] def of(value: BigDecimal): Amount = carry(value)

  enum Usable derives CanEqual:
    case Usable, Unusable

  final case class State(
      limit: Limit,
      used: BigDecimal,
      remaining: BigDecimal,
      reserve: BigDecimal,
      usable: Usable,
      freesAt: Option[Spend.At]
  ) derives CanEqual:
    def headroom: BigDecimal = (Amount.value(limit.amount) - reserve - used).max(0)

  final case class Verdict(usable: Usable, freesAt: Option[Spend.At]) derives CanEqual

  final case class Headroom(tokens: Option[BigDecimal], usd: Option[BigDecimal]) derives CanEqual

  def admitted(
      limit: Limit,
      reserve: Allowance.Reserve,
      standing: Option[Admissions.Standing],
      frees: Option[Spend.At]
  ): State =
    val cap = Amount.value(limit.amount)
    val used = standing.fold(BigDecimal(0))(found =>
      Measure.amount(limit.measure, Admissions.Units.count(found.settled) + Admissions.Units.count(found.reserved))
    )
    val usable = standing.forall(found => Admissions.Units.count(found.available) > 0)
    State(
      limit = limit,
      used = used,
      remaining = (cap - used).max(0),
      reserve = cap * Allowance.Reserve.percent(reserve) / 100,
      usable = if usable then Usable.Usable else Usable.Unusable,
      freesAt = if usable then None else frees
    )

  def verdict(states: Vector[State]): Verdict =
    val blocked = states.filter(_.usable == Usable.Unusable)
    if blocked.isEmpty then Verdict(Usable.Usable, None)
    else if blocked.exists(_.freesAt.isEmpty) then Verdict(Usable.Unusable, None)
    else Verdict(Usable.Unusable, blocked.flatMap(_.freesAt).maxByOption(Spend.At.instant))

  def headroom(states: Vector[State]): Headroom =
    def least(measure: Measure) = states.filter(_.limit.measure == measure).map(_.headroom).minOption
    Headroom(tokens = least(Measure.Tokens).map(_.setScale(0, BigDecimal.RoundingMode.FLOOR)), usd = least(Measure.Usd))

  def of(amount: Amount, measure: Measure, window: Window): Either[Misread, Limit] =
    val value = Amount.value(amount)
    if value <= 0 then
      Left(
        Misread.OutOfRange(
          Misread.What.Amount,
          Misread.Text.of(value.toString),
          low = Some(Misread.Text.of("0")),
          high = None
        )
      )
    else if measure == Measure.Tokens && !value.isWhole then
      Left(Misread.Unreadable(Misread.What.Amount, Misread.Text.of(value.toString), Misread.Text.all("500000")))
    else Right(Limit(amount, measure, window))

  @tailrec private def freedAt(
      counted: Vector[Spend],
      measure: Measure,
      window: Window,
      left: BigDecimal,
      threshold: BigDecimal
  ): Option[Spend.At] =
    counted.headOption match
      case None        => None
      case Some(spend) =>
        val after = left - spend.amount(measure)
        if after < threshold then Some(window.frees(spend.at))
        else freedAt(counted.drop(1), measure, window, left = after, threshold = threshold)

  type Spec = Spec.T
  object Spec extends Newtype[String, Pure]:
    def limit(spec: Spec): Either[Misread, Limit] = written(unwrap(spec))

    private[models] def written(raw: String): Either[Misread, Limit] =
      val text = raw.trim
      val examples = Misread.Text.all("500k tokens/5h", "5 usd/day")
      text.lastIndexOf('/') match
        case -1    => Left(Misread.Unreadable(Misread.What.Limit, Misread.Text.of(text), examples))
        case slash =>
          val words = text.substring(0, slash).trim.split("\\s+").toVector.filter(_.nonEmpty)
          val measured: Either[Misread, (BigDecimal, Measure)] = words match
            case Vector(dollars) if dollars.startsWith("$") => amount(dollars).map(_ -> Measure.Usd)
            case Vector(count, word)                        =>
              Measure
                .named(word)
                .toRight(
                  Misread.Unknown(
                    Misread.What.Measure,
                    Misread.Text.of(word),
                    Measure.values.toVector.map(measure => Misread.Text.of(Measure.word(measure)))
                  )
                )
                .flatMap(measure => amount(count).map(_ -> measure))
            case _ => Left(Misread.Unreadable(Misread.What.Limit, Misread.Text.of(text), examples))
          for
            (value, measure) <- measured
            window <- Window.Text.rolling(Window.Text.lift.carried(Misread.Text.of(text.substring(slash + 1))))
            limit <- of(Amount.of(value), measure, window)
          yield limit

    private def amount(raw: String): Either[Misread, BigDecimal] =
      val text = raw.trim.stripPrefix("$")
      val (number, multiple) = text.lastOption match
        case Some('k' | 'K') => (text.init, BigDecimal(1_000L))
        case Some('m' | 'M') => (text.init, BigDecimal(1_000_000L))
        case Some('g' | 'G') => (text.init, BigDecimal(1_000_000_000L))
        case _               => (text, BigDecimal(1))
      Try(BigDecimal(number.trim)).toOption
        .map(_ * multiple)
        .filter(_ > 0)
        .toRight(Misread.Unreadable(Misread.What.Amount, Misread.Text.of(raw), Misread.Text.all("500k", "5", "$5")))

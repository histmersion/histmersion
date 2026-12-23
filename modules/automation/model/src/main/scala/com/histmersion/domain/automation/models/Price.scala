package com.histmersion
package domain.automation.models

import domain.kernel.problem.Problems
import kernel.Newtype
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

import scala.util.Try

final case class Price(
    input: Price.Rate,
    output: Price.Rate,
    cacheRead: Option[Price.Rate],
    cacheWrite: Option[Price.Rate]
) derives CanEqual:
  def cost(usage: Usage): Price.Usd =
    val plain = (usage.input.count - usage.cacheRead.count - usage.cacheWrite.count).max(0L)
    Price.Usd.of(
      (BigDecimal(plain) * Price.Rate.perMillion(input) +
        BigDecimal(usage.cacheRead.count) * Price.Rate.perMillion(cacheRead.getOrElse(input)) +
        BigDecimal(usage.cacheWrite.count) * Price.Rate.perMillion(cacheWrite.getOrElse(input)) +
        BigDecimal(usage.output.count) * Price.Rate.perMillion(output)) / Price.million
    )

  def dearestInput: Price.Rate =
    Price.Rate.dearest(Vector(input) ++ cacheRead.toVector ++ cacheWrite.toVector)

  private[models] def free: Boolean =
    (Vector(input, output) ++ cacheRead.toVector ++ cacheWrite.toVector).forall(Price.Rate.zero)

object Price:
  private def million: BigDecimal = BigDecimal(10).pow(6)

  type Rate = Rate.T
  object Rate extends Newtype[BigDecimal, Pure]:
    private[models] def perMillion(rate: Rate): BigDecimal = unwrap(rate)
    private[models] def of(perMillion: BigDecimal): Rate = carry(perMillion)
    private[models] def dearest(rates: Vector[Rate]): Rate = carry(rates.map(unwrap).max)
    private[models] def zero(rate: Rate): Boolean = unwrap(rate).signum == 0

  type Usd = Usd.T
  object Usd extends Newtype[BigDecimal, Pure]:
    def none: Usd = carry(BigDecimal(0))
    private[models] def of(amount: BigDecimal): Usd = carry(amount)
    private[models] def amount(usd: Usd): BigDecimal = unwrap(usd)
    extension (usd: Usd) def +(other: Usd): Usd = carry(unwrap(usd) + unwrap(other))
    def reach(spent: Usd, cap: Usd): Admissions.Reach =
      if unwrap(cap).signum > 0 && unwrap(spent) >= unwrap(cap) then Admissions.Reach.Reached
      else Admissions.Reach.Under
    def total(costs: Vector[Usd]): Usd = carry(costs.map(unwrap).sum)

  type Spec = Spec.T
  object Spec extends Newtype[String, Pure]:
    def prices(spec: Spec): Either[Problems, Map[ModelRef.Model, Price]] =
      val entries = unwrap(spec).split(';').toVector.map(_.trim).filter(_.nonEmpty)
      val read = entries.map(entry)
      NonEmptyVector.from(read.collect { case Left(misread) => misread }) match
        case Some(problems) => Left(problems)
        case None           =>
          val priced = read.collect { case Right(pair) => pair }
          val models = priced.map(_._1)
          NonEmptyVector
            .from(
              models
                .diff(models.distinct)
                .distinct
                .map(model => Misread.Repeated(Misread.What.Price, Misread.Text.from(model)))
            )
            .toLeft(priced.toMap)

    private def entry(written: String): Either[Misread, (ModelRef.Model, Price)] =
      val equals = written.lastIndexOf('=')
      val model = if equals > 0 then written.substring(0, equals).trim else ""
      val rates = if equals > 0 then written.substring(equals + 1).split('/').toVector.map(_.trim) else Vector.empty
      val amounts = rates.map(rate => Try(BigDecimal(rate)).toOption.filter(_ >= 0))
      val unreadable = Misread.Unreadable(
        Misread.What.Price,
        Misread.Text.of(written),
        Misread.Text.all("claude-opus=15/75", "m=3/15/0.3/3.75")
      )
      if model.isEmpty then Left(unreadable)
      else if amounts.exists(_.isEmpty) then
        Left(
          Misread
            .OutOfRange(Misread.What.Price, Misread.Text.of(written), low = Some(Misread.Text.of("0")), high = None)
        )
      else
        val named = ModelRef.Model.lift.carried(Misread.Text.of(model))
        amounts.flatten.map(Rate.of) match
          case Vector(input, output) =>
            Right(named -> Price(input = input, output = output, cacheRead = None, cacheWrite = None))
          case Vector(input, output, cacheRead, cacheWrite) =>
            Right(
              named -> Price(input = input, output = output, cacheRead = Some(cacheRead), cacheWrite = Some(cacheWrite))
            )
          case _ => Left(unreadable)

package com.histmersion
package domain.automation.models

import domain.kernel.problem.Problems
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.time.Clock

final class ReservingClient(
    client: ModelClient,
    admissions: Admissions,
    caps: Vector[ReservingClient.Counted],
    terms: ReservingClient.Terms,
    clock: Clock
) extends ModelClient:
  def ref: ModelRef = client.ref
  def features: Set[ModelClient.Feature] = client.features

  def turn(request: ModelTurn.Request): Either[Problems, ModelTurn] =
    val bound = terms.bound(request)
    admissions.reserve(caps.flatMap(_.claim(bound)), Spend.At.now(clock)).flatMap { reservation =>
      var settled = Map.empty[Admissions.Cap.Key, Admissions.Units]
      try
        val answer = client.turn(request)
        settled = answer.toOption.flatMap(_.usage).fold(Map.empty)(usage => terms.actual(caps, usage))
        answer
      finally
        val _ = admissions.settle(reservation, settled, Spend.At.now(clock))
    }

object ReservingClient:
  enum Counted derives CanEqual:
    case Tokens(cap: Admissions.Cap.Key)
    case BudgetTokens(cap: Admissions.Cap.Key, cacheRead: Weight)
    case Usd(cap: Admissions.Cap.Key)

    private[models] def claim(bound: Bound): Option[Admissions.Claim] = this match
      case Tokens(cap)          => Some(Admissions.Claim(cap, Admissions.Bound.Of(bound.tokens)))
      case BudgetTokens(cap, _) => Some(Admissions.Claim(cap, Admissions.Bound.Of(bound.tokens)))
      case Usd(cap)             =>
        Option.when(Admissions.Units.count(bound.usd) > 0)(Admissions.Claim(cap, Admissions.Bound.Of(bound.usd)))

  type Weight = Weight.T
  object Weight extends Newtype[BigDecimal, Pure]:
    private[models] def of(share: BigDecimal): Weight = carry(share)
    private[models] def share(weight: Weight): BigDecimal = unwrap(weight).max(0).min(1)

  final case class Bound(tokens: Admissions.Units, usd: Admissions.Units) derives CanEqual

  final case class Terms(billing: Billing, overhead: Usage.Tokens):
    def bound(request: ModelTurn.Request): Bound =
      val input = ModelTurn.Written.Bytes.count(request.sent) + overhead.count
      val output = ToolLoop.MaxTokens.tokens(request.maxTokens)
      val usd = billing match
        case Billing.Plan(_)        => BigDecimal(0)
        case Billing.Metered(price) =>
          (BigDecimal(input) * Price.Rate.perMillion(price.dearestInput) +
            BigDecimal(output) * Price.Rate.perMillion(price.output)) / BigDecimal(10).pow(6)
      Bound(tokens = Admissions.Units.counted(BigInt(input + output)), usd = Admissions.Units.of(Measure.Usd, usd))

    private[models] def actual(
        caps: Vector[Counted],
        usage: Usage
    ): Map[Admissions.Cap.Key, Admissions.Units] =
      caps.map {
        case Counted.Tokens(cap) =>
          cap -> Admissions.Units.counted(BigInt(usage.input.count.max(0L) + usage.output.count.max(0L)))
        case Counted.BudgetTokens(cap, weight) =>
          val read = usage.cacheRead.count.max(0L)
          val plain = (usage.input.count - read).max(0L)
          cap -> Admissions.Units.of(
            Measure.Tokens,
            BigDecimal(plain + usage.output.count.max(0L)) + BigDecimal(read) * Weight.share(weight)
          )
        case Counted.Usd(cap) => cap -> Admissions.Units.usd(billing.cost(usage))
      }.toMap

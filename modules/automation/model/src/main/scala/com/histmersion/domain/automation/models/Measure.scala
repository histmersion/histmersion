package com.histmersion
package domain.automation.models

import java.util.Locale

enum Measure derives CanEqual:
  case Tokens, Usd

object Measure:
  private def nanosPerUsd: BigDecimal = BigDecimal(10).pow(9)

  private[models] def word(measure: Measure): String = measure match
    case Tokens => "tokens"
    case Usd    => "usd"

  private[models] def named(word: String): Option[Measure] =
    values.find(measure => Measure.word(measure) == word.trim.toLowerCase(Locale.ROOT))

  private[models] def units(measure: Measure, amount: BigDecimal): BigInt = measure match
    case Tokens => ceiling(amount)
    case Usd    => ceiling(amount * nanosPerUsd)

  private[models] def whole(measure: Measure, amount: BigDecimal): BigInt =
    val scaled = measure match
      case Tokens => amount
      case Usd    => amount * nanosPerUsd
    scaled.setScale(0, BigDecimal.RoundingMode.FLOOR).toBigInt.max(BigInt(0))

  private[models] def amount(measure: Measure, units: BigInt): BigDecimal = measure match
    case Tokens => BigDecimal(units)
    case Usd    => BigDecimal(units) / nanosPerUsd

  private def ceiling(amount: BigDecimal): BigInt =
    amount.setScale(0, BigDecimal.RoundingMode.CEILING).toBigInt

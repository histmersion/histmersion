package com.histmersion
package domain.automation.models

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

enum Billing derives CanEqual:
  case Plan(pool: Billing.Pool)
  case Metered(price: Price)

  def cost(usage: Usage): Price.Usd = this match
    case Plan(_)        => Price.Usd.none
    case Metered(price) => price.cost(usage)

  def paid: Chain.Paid = this match
    case Plan(_)                      => Chain.Paid.Free
    case Metered(price) if price.free => Chain.Paid.Free
    case Metered(_)                   => Chain.Paid.Paid

object Billing:
  type Pool = Pool.T
  object Pool extends Newtype[String, Pure]

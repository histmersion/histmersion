package com.histmersion
package util.data.checks

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

final case class Rule(name: Rule.Name, fix: Option[Rule.Fix], report: Rule.Order = Rule.Order(0)) derives CanEqual

object Rule:
  type Name = Name.T
  object Name extends Newtype[String, Pure]:
    def asked(requested: Vector[Name]): Vector[Name] =
      requested.map(name => unwrap(name).trim).filter(_.nonEmpty).map(carry)

    def normalised(name: Name): Name = carry(unwrap(name).trim.toLowerCase(Locale.ROOT))

  type Order = Order.T
  object Order extends Newtype[Int, Pure]

  type Rank = Rank.T
  object Rank extends Newtype[Int, Pure]

  enum Selection derives CanEqual:
    case EveryFix, WhenNamed

  final case class Fix(rank: Rank, selection: Selection) derives CanEqual

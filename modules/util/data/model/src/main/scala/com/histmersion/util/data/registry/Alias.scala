package com.histmersion
package util.data.registry

import kernel.Newtype
import util.data.exchange.Kind
import util.database.Schema

import io.github.iltotore.iron.constraint.any.Pure

final case class Alias(
    noun: Alias.Noun,
    word: Alias.Word,
    record: Alias.Column,
    alias: Alias.Column,
    target: Schema.Column,
    labels: Option[Kind],
    order: Alias.Order
) derives CanEqual

object Alias:
  type Noun = Noun.T
  object Noun extends Newtype[String, Pure]

  type Word = Word.T
  object Word extends Newtype[String, Pure]

  type Order = Order.T
  object Order extends Newtype[Int, Pure]

  final case class Column(table: Schema.Table, name: Schema.Column) derives CanEqual

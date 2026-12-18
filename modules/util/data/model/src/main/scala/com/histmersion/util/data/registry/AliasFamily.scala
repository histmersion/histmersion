package com.histmersion
package util.data.registry

import kernel.Newtype
import util.data.exchange.Kind
import util.database.Schema

import io.github.iltotore.iron.constraint.any.Pure

final case class AliasFamily(
    noun: AliasFamily.Noun,
    word: AliasFamily.Word,
    record: AliasFamily.Column,
    alias: AliasFamily.Column,
    target: Schema.Column,
    labels: Option[Kind],
    order: AliasFamily.Order
) derives CanEqual:
  def rule: AliasFamily.Rule = AliasFamily.Rule.of(word)
  def followed(asked: AliasFamily.Label, now: AliasFamily.Label): Option[AliasFamily.Note] =
    AliasFamily.Note.followed(this, asked = asked, now = now)

object AliasFamily:
  type Label = Label.T
  object Label extends Newtype[String, Pure]

  type Rule = Rule.T
  object Rule extends Newtype[String, Pure]:
    def of(word: Word): Rule = carry(
      s"The old $word stays an alias: every read and every write that names it (put, patch, delete, rename, a " +
        s"reference) goes to the record under its new $word, and the answer names the new $word."
    )

  type Note = Note.T
  object Note extends Newtype[String, Pure]:
    def followed(family: AliasFamily, asked: Label, now: Label): Option[Note] =
      Option.when(asked != now)(
        carry(s"_`$asked` is an old ${family.word} of this ${family.noun} — it went to `$now`._")
      )

  type Noun = Noun.T
  object Noun extends Newtype[String, Pure]

  type Word = Word.T
  object Word extends Newtype[String, Pure]

  type Order = Order.T
  object Order extends Newtype[Int, Pure]

  final case class Column(table: Schema.Table, name: Schema.Column) derives CanEqual

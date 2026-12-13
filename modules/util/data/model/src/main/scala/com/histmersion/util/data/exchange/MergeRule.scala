package com.histmersion
package util.data.exchange

import kernel.Newtype
import util.database.Schema

import io.github.iltotore.iron.constraint.numeric.Positive

final case class MergeRule(
    kind: Kind,
    label: Option[MergeRule.Label],
    referable: MergeRule.Referable,
    planning: MergeRule.Planning
) derives CanEqual

object MergeRule:
  final case class Label(table: Schema.Table, column: Schema.Column, projection: Projection = Projection.Whole)
      derives CanEqual

  enum Projection derives CanEqual:
    case Whole
    case Prefix(length: Length)

  type Length = Length.T
  object Length extends Newtype[Int, Positive]

  enum Referable derives CanEqual:
    case Yes, No

  enum Planning derives CanEqual:
    case Active, Inactive

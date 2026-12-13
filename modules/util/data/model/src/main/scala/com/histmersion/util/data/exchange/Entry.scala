package com.histmersion
package util.data.exchange

import kernel.Newtype
import util.database.Schema

import io.github.iltotore.iron.constraint.any.Pure

final case class Entry(
    name: Entry.Name,
    record: Option[Kind],
    table: Option[Schema.Table],
    steps: Vector[Entry.Step],
    blobs: Vector[Entry.Blob]
) derives CanEqual

object Entry:
  type Name = Name.T
  object Name extends Newtype[String, Pure]:
    def codepoint: Ordering[Name] = Ordering.fromLessThan { (left, right) =>
      val a = unwrap(left).codePoints().iterator()
      val b = unwrap(right).codePoints().iterator()
      var result = 0
      while result == 0 && a.hasNext && b.hasNext do result = Integer.compare(a.nextInt(), b.nextInt())
      if result != 0 then result < 0 else !a.hasNext && b.hasNext
    }

  enum Stage derives CanEqual:
    case Rows, AfterBlobs, Derived

  type Rank = Rank.T
  object Rank extends Newtype[Int, Pure]

  final case class Step(stage: Stage, rank: Rank) derives CanEqual

  enum Blob derives CanEqual:
    case Body, Original, Asset

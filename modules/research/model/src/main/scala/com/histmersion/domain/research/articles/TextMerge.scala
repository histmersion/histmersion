package com.histmersion
package domain.research.articles

import kernel.Newtype
import util.data.exchange.Diff3

import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

final case class TextMerge(base: Article.Body, left: Article.Body, right: Article.Body):
  def result: TextMerge.Result =
    Diff3(
      base = Diff3.Text.lift.carried(base),
      left = Diff3.Text.lift.carried(left),
      right = Diff3.Text.lift.carried(right)
    ).result.transformInto[TextMerge.Result]

object TextMerge:
  type Line = Line.T
  object Line extends Newtype[String, Pure]

  enum Hunk derives CanEqual:
    case Agreed(lines: Vector[Line])
    case Conflict(base: Vector[Line], left: Vector[Line], right: Vector[Line])

  final case class Result(hunks: Vector[Hunk]) derives CanEqual:
    def body: Option[Article.Body] =
      this.transformInto[Diff3.Result].text.map(Article.Body.lift.carried(_))

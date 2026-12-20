package com.histmersion
package domain.automation.models

import domain.kernel.problem.{Outcome, Problem as KernelProblem}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

enum Misread extends KernelProblem derives CanEqual:
  case Unreadable(what: Misread.What, text: Misread.Text, examples: Vector[Misread.Text])
  case OutOfRange(what: Misread.What, text: Misread.Text, low: Option[Misread.Text], high: Option[Misread.Text])
  case Repeated(what: Misread.What, text: Misread.Text)
  case Unknown(what: Misread.What, text: Misread.Text, known: Vector[Misread.Text])

  def outcome: Outcome = this match
    case Unreadable(_, _, _) | OutOfRange(_, _, _, _) | Repeated(_, _) | Unknown(_, _, _) => Outcome.Usage

object Misread:
  enum What derives CanEqual:
    case Model, Limit, Amount, Measure, Window, Target, Reserve, Allowance, Price, Floor, Pool

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    private[models] def of(raw: String): Text = carry(raw)
    private[models] def all(raws: String*): Vector[Text] = raws.toVector.map(carry)
    private[models] def from[F, D](value: F)(using source: Newtype.Lift[F, String, D]): Text = lift.carried(value)

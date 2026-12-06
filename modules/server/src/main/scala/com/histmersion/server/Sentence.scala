package com.histmersion.server

import com.histmersion.api.kernel.problem.Problem as WireProblem
import com.histmersion.kernel.Newtype
import com.histmersion.operations.registry.Undecodable
import com.histmersion.util.database.Schema
import io.github.iltotore.iron.constraint.any.Pure

type Sentence = Sentence.T

object Sentence extends Newtype[String, Pure]:
  def undecodable(input: Undecodable.Input, failure: Undecodable.Failure): WireProblem.Text =
    val named = text(input)
    val said = failure match
      case Undecodable.Failure.Missing               => s"$named is required"
      case Undecodable.Failure.Repeated(sent)        => s"$named '${text(sent)}' is given more than once"
      case Undecodable.Failure.Unknown(sent, known)  => s"unknown $named '${text(sent)}'${oneOf(known)}"
      case Undecodable.Failure.Unreadable(sent)      => s"'${text(sent)}' is not a $named"
      case Undecodable.Failure.Unparsable(reported)  => s"the json data at $named cannot be read — ${text(reported)}"
      case Undecodable.Failure.Below(sent, least)    => s"$named ${text(sent)} is below ${text(least)}"
      case Undecodable.Failure.Above(sent, greatest) => s"$named ${text(sent)} is above ${text(greatest)}"
      case Undecodable.Failure.Malformed(sent, rule) => s"'${text(sent)}' is not a $named: ${text(rule)}"
    WireProblem.Text.lift.carried(carry(said))

  def unreadable(table: Schema.Table, column: Schema.Column): WireProblem.Text =
    WireProblem.Text.lift.carried(
      carry(s"a value stored in ${text(table)}.${text(column)} cannot be read; the data needs a repair")
    )

  private def oneOf(known: Vector[Undecodable.Sent]): String =
    if known.isEmpty then "" else known.map(text).mkString(" (one of: ", ", ", ")")

  private def text[F](value: F)(using source: Newtype.Lift[F, String, Pure]): String =
    val sentence: Sentence = lift.carried(value)
    unwrap(sentence)

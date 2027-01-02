package com.histmersion
package server

import api.kernel.problem.Problem as WireProblem
import kernel.Newtype
import kernel.boundary.json.Undeclared
import operations.registry.Undecodable
import util.database.Schema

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
      case Undecodable.Failure.Stray(keys)           => s"the json data at $named cannot be read — ${stray(keys)}"
      case Undecodable.Failure.Unasked(known)        =>
        val taken = if known.isEmpty then "it takes none" else known.map(text).mkString("it takes: ", ", ", "")
        s"unknown query parameter '$named' — $taken"
    WireProblem.Text.lift.carried(carry(said))

  def pointers(failure: Undecodable.Failure): Vector[WireProblem.Pointer] = failure match
    case Undecodable.Failure.Stray(found) =>
      found.paths.map(path => WireProblem.Pointer.lift.carried(carry(path.map(step => s"/${escaped(step)}").mkString)))
    case Undecodable.Failure.Missing | Undecodable.Failure.Repeated(_) | Undecodable.Failure.Unknown(_, _) |
        Undecodable.Failure.Unreadable(_) | Undecodable.Failure.Unparsable(_) | Undecodable.Failure.Below(_, _) |
        Undecodable.Failure.Above(_, _) | Undecodable.Failure.Malformed(_, _) | Undecodable.Failure.Unasked(_) =>
      Vector.empty

  private def escaped(step: Undeclared.Name): String = text(step).replace("~", "~0").replace("/", "~1")

  private def stray(found: Undeclared): String =
    val where = if found.at.isEmpty then "" else found.at.map(text).mkString("", ".", ": ")
    val declared = found.declared.map(text).mkString(", ")
    val said = found.keys.flatMap { key =>
      val named = text(key.name)
      s"unknown key '$named' (one of: $declared)" +: key.belongs.toVector.map { path =>
        val under = path.map(text).mkString(".")
        s"'$named' belongs under '$under' ($under.$named)"
      }
    }
    where + said.mkString("; ")

  def unreadable(table: Schema.Table, column: Schema.Column): WireProblem.Text =
    WireProblem.Text.lift.carried(
      carry(s"a value stored in ${text(table)}.${text(column)} cannot be read; the data needs a repair")
    )

  def uncorrected(table: Schema.Table, column: Schema.Column): WireProblem.Text =
    WireProblem.Text.lift.carried(
      carry(
        s"a span stored in ${located(table, column)} has a year 0 or a year outside -10000000 to 1000000, " +
          "which this version does not accept; run `histmersion-server --correct-spans` once, then retry"
      )
    )

  private def located(table: Schema.Table, column: Schema.Column): String =
    if text(column) == "?column?" || text(table) == "a computed value" then "the database"
    else s"${text(table)}.${text(column)}"

  private def oneOf(known: Vector[Undecodable.Sent]): String =
    if known.isEmpty then "" else known.map(text).mkString(" (one of: ", ", ", ")")

  private def text[F](value: F)(using source: Newtype.Lift[F, String, Pure]): String =
    val sentence: Sentence = lift.carried(value)
    unwrap(sentence)

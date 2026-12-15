package com.histmersion
package util.data.exchange

import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import util.data.verified.exchange.{Mapping, Selection}
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

import scala.annotation.tailrec

final class PlanRelabels private (val renames: Vector[PlanRelabels.Rename])

object PlanRelabels:
  type Label = Label.T
  object Label extends Newtype[String, Pure]:
    def codepoint: Ordering[Label] =
      Ordering.by((value: Label) => Bundle.Cursor.lift.carried(value))(using Bundle.Cursor.codepoint)

  final case class Rename(from: Label, to: Label) derives CanEqual

  enum Refused extends Problem derives CanEqual:
    case Invalid
    def outcome: Outcome = Outcome.Conflict

  def of(taken: Set[Label], proposed: Vector[Rename]): Either[Problems, PlanRelabels] =
    val renames = proposed.distinct.sortBy(_.from)(using Label.codepoint)
    val names = (taken.toVector ++ renames.flatMap(rename => Vector(rename.from, rename.to))).distinct
      .sorted(using Label.codepoint)
    val keys = names.zipWithIndex.map((name, index) => name -> Mapping.Key(BigInt(index))).toMap
    @tailrec def occupied(rest: List[Label], selection: Selection): Selection = rest match
      case Nil          => selection
      case name :: tail => occupied(tail, Selection.taking(selection, keys(name)))
    @tailrec def selected(rest: List[Rename], selection: Selection): Selection = rest match
      case Nil            => selection
      case rename :: tail =>
        selected(tail, Selection.mapping(selection, Mapping(from = keys(rename.from), to = keys(rename.to))))
    val selection = selected(renames.toList, occupied(taken.toList, Selection.empty))
    if Selection.accepted(Selection.renames(selection)) then Right(new PlanRelabels(renames))
    else Left(NonEmptyVector.one(Refused.Invalid))

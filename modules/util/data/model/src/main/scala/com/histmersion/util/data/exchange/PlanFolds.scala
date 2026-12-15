package com.histmersion
package util.data.exchange

import domain.kernel.entity.Id
import domain.kernel.problem.{Outcome, Problem, Problems}
import util.data.verified.exchange.{Mapping, Selection}
import util.identity.Record
import util.nonempty.NonEmptyVector

import scala.annotation.tailrec

final class PlanFolds private (
    val folds: Vector[PlanFolds.Fold],
    keys: Vector[Id[Record]],
    selection: Selection
):
  def target(uid: Id[Record]): Id[Record] =
    val index = keys.indexOf(uid)
    if index < 0 then uid
    else keys(Selection.folded(selection, Mapping.Key(BigInt(index))).rank.toInt)

object PlanFolds:
  final case class Fold(from: Id[Record], to: Id[Record]) derives CanEqual

  enum Refused extends Problem derives CanEqual:
    case Invalid
    def outcome: Outcome = Outcome.Conflict

  def of(proposed: Vector[Fold]): Either[Problems, PlanFolds] =
    val folds = proposed.distinct.sortWith((one, other) =>
      if one.from == other.from then one.to.precedes(other.to) else one.from.precedes(other.from)
    )
    val keys = folds.flatMap(fold => Vector(fold.from, fold.to)).distinct.sortWith(_.precedes(_))
    val indexed = keys.zipWithIndex.map((uid, index) => uid -> Mapping.Key(BigInt(index))).toMap
    @tailrec def selected(rest: List[Fold], selection: Selection): Selection = rest match
      case Nil          => selection
      case fold :: tail =>
        selected(tail, Selection.mapping(selection, Mapping(from = indexed(fold.from), to = indexed(fold.to))))
    val selection = selected(folds.toList, Selection.empty)
    if Selection.accepted(Selection.folds(selection)) then Right(new PlanFolds(folds, keys, selection))
    else Left(NonEmptyVector.one(Refused.Invalid))

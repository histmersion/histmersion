package com.histmersion
package domain.media.assets

import scala.annotation.tailrec

final case class Reconciled(renames: List[(NewFigure.Name, NewFigure.Name)], deletes: List[NewFigure.Name])

object Reconciled:
  def of(existing: List[(NewFigure.Name, Sha256)], incoming: List[(NewFigure.Name, Sha256)]): Reconciled =
    val incomingNames = incoming.map(_._1).toSet
    val byName = existing.filter((n, _) => incomingNames(n)).map(_._1).toSet
    @tailrec def rename(
        rest: List[(NewFigure.Name, Sha256)],
        acc: List[(NewFigure.Name, NewFigure.Name)],
        used: Set[NewFigure.Name]
    ): Reconciled =
      rest match
        case Nil                 => Reconciled(acc.reverse, existing.map(_._1).filterNot(used))
        case (name, sha) :: tail =>
          existing.find((n, s) => s == sha && !used(n)) match
            case Some((from, _)) => rename(tail, (from -> name) :: acc, used + from)
            case None            => rename(tail, acc, used)
    rename(incoming.filterNot((n, _) => byName(n)), Nil, byName)

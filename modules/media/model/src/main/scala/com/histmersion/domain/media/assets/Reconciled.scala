package com.histmersion
package domain.media.assets

import scala.annotation.tailrec

final case class Reconciled(renames: Vector[(Name, Name)], deletes: Vector[Name])

object Reconciled:
  def of(existing: Vector[(Name, Bytes.Digest)], incoming: Vector[(Name, Bytes.Digest)]): Reconciled =
    val incomingNames = incoming.map(_._1).toSet
    val retained = existing.map(_._1).filter(incomingNames).toSet
    @tailrec def loop(rest: List[(Name, Bytes.Digest)], used: Set[Name], moves: Vector[(Name, Name)]): Reconciled =
      rest match
        case Nil                  => Reconciled(moves, existing.map(_._1).filterNot(used))
        case (name, hash) :: tail =>
          existing.find(entry => entry._2 == hash && !used(entry._1)) match
            case Some((previous, _)) => loop(tail, used + previous, moves :+ (previous -> name))
            case None                => loop(tail, used, moves)
    loop(incoming.filterNot(entry => retained(entry._1)).toList, retained, Vector.empty)

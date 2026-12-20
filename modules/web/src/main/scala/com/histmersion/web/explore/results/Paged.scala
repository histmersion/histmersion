package com.histmersion
package web.explore.results

import scala.annotation.tailrec

final case class Paged[A, N] private (rows: Vector[A], next: Option[N]):
  def appended[K](page: Vector[A], following: Option[N])(using keyed: Paged.Keyed[A, K]): Paged[A, N] =
    @tailrec def loop(rest: Vector[A], seen: Set[K], kept: Vector[A]): Vector[A] = rest match
      case row +: tail =>
        val key = keyed.key(row)
        if seen.contains(key) then loop(rest = tail, seen = seen, kept = kept)
        else loop(rest = tail, seen = seen + key, kept = kept :+ row)
      case _ => kept
    Paged(loop(rest = page, seen = rows.map(keyed.key).toSet, kept = rows), following)

  def ranked: Vector[(Paged.Rank, A)] = rows.zipWithIndex.map((row, index) => (Paged.Rank(index), row))

object Paged:
  trait Keyed[A, K]:
    def key(row: A): K

  final case class Rank(position: Int) derives CanEqual

  object Rank:
    given Ordering[Rank] = Ordering.by(_.position)

  def empty[A, N]: Paged[A, N] = Paged(Vector.empty, None)

  def first[A, N, K](page: Vector[A], following: Option[N])(using Keyed[A, K]): Paged[A, N] =
    empty[A, N].appended(page, following)

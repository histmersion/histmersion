package com.histmersion.domain.personal

import com.histmersion.domain.kernel.paging.Paging
import com.histmersion.domain.kernel.problem.{Problem, Problems}
import com.histmersion.util.nonempty.NonEmptyVector

final class Readables private (byKind: Map[Target.Kind, Readable]):
  def kinds: Set[Target.Kind] = byKind.keySet

  def unread(kind: Target.Kind, read: Set[Target.Item], page: Paging): Either[Problems, Paging.Paged[Readable.Unread]] =
    byKind.get(kind).fold(Right(page.of(Vector.empty)))(owner => owner.unread(kind, read, page))

object Readables:
  def none: Readables = new Readables(Map.empty)

  def of(all: Vector[Readable]): Either[Problems, Readables] =
    val claims = all.flatMap(owner => owner.kinds.toVector.map(kind => kind -> owner))
    val claimed: Vector[Problem] = claims
      .groupBy((kind, _) => kind)
      .collect { case (kind, owners) if owners.sizeIs > 1 => Readable.Problem.Claimed(kind) }
      .toVector
    NonEmptyVector.from(claimed).toLeft(new Readables(claims.toMap))

package com.histmersion.domain.personal

import com.histmersion.domain.kernel.problem.{Problem, Problems}
import com.histmersion.util.nonempty.NonEmptyVector
import scala.annotation.tailrec

final class Referables private (byKind: Map[Target.Kind, Referable]):
  def kinds: Set[Target.Kind] = byKind.keySet

  def missing: Set[Target.Kind] = Target.Kind.values.toSet -- byKind.keySet

  def resolved(item: Target.Item): Either[Problems, Target.Item] =
    byKind.get(item.kind) match
      case None        => Right(item)
      case Some(owner) => owner.resolve(item.kind, item.key).map(_.getOrElse(item))

  def describe(items: Set[Target.Item]): Either[Problems, Map[Target.Item, Referable.Described]] =
    @tailrec def loop(
        owners: List[(Referable, Set[Target.Item])],
        described: Map[Target.Item, Referable.Described]
    ): Either[Problems, Map[Target.Item, Referable.Described]] =
      owners match
        case Nil                    => Right(described)
        case (owner, asked) :: rest =>
          owner.describe(asked) match
            case Left(problems) => Left(problems)
            case Right(found)   => loop(rest, described ++ found)
    loop(
      items.groupBy(_.kind).toList.flatMap((kind, asked) => byKind.get(kind).map(owner => (owner, asked))),
      Map.empty
    )

  def shown(item: Target.Item, stored: Option[Target.Label]): Either[Problems, Referable.Shown] =
    describe(Set(item)).map(described => Referable.Shown.of(item, stored, described.get(item)))

object Referables:
  def none: Referables = new Referables(Map.empty)

  def of(all: Vector[Referable]): Either[Problems, Referables] =
    val claims = all.flatMap(owner => owner.kinds.toVector.map(kind => kind -> owner))
    val claimed: Vector[Problem] = claims
      .groupBy((kind, _) => kind)
      .collect { case (kind, owners) if owners.sizeIs > 1 => Referable.Problem.Claimed(kind) }
      .toVector
    NonEmptyVector.from(claimed).toLeft(new Referables(claims.toMap))

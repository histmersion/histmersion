package com.histmersion.util.identity

import com.histmersion.domain.kernel.problem.{Problem, Problems}
import com.histmersion.util.nonempty.NonEmptyVector
import scala.annotation.tailrec

final class Referables private (byKind: Map[Reference.Kind, Referable]):
  def kinds: Set[Reference.Kind] = byKind.keySet

  def missing: Set[Reference.Kind] = Reference.Kind.values.toSet -- byKind.keySet

  def resolved(reference: Reference): Either[Problems, Reference] =
    byKind.get(reference.kind) match
      case None        => Right(reference)
      case Some(owner) => owner.resolve(reference.kind, reference.key).map(_.getOrElse(reference))

  def describe(references: Set[Reference]): Either[Problems, Map[Reference, Referable.Described]] =
    @tailrec def loop(
        owners: List[(Referable, Set[Reference])],
        described: Map[Reference, Referable.Described]
    ): Either[Problems, Map[Reference, Referable.Described]] =
      owners match
        case Nil                    => Right(described)
        case (owner, asked) :: rest =>
          owner.describe(asked) match
            case Left(problems) => Left(problems)
            case Right(found)   => loop(rest, described ++ found)
    loop(
      references.groupBy(_.kind).toList.flatMap((kind, asked) => byKind.get(kind).map(owner => (owner, asked))),
      Map.empty
    )

object Referables:
  def none: Referables = new Referables(Map.empty)

  def of(all: Vector[Referable]): Either[Problems, Referables] =
    val claims = all.flatMap(owner => owner.kinds.toVector.map(kind => kind -> owner))
    val claimed: Vector[Problem] = claims
      .groupBy((kind, _) => kind)
      .collect { case (kind, owners) if owners.sizeIs > 1 => Referable.Problem.Claimed(kind) }
      .toVector
    NonEmptyVector.from(claimed).toLeft(new Referables(claims.toMap))

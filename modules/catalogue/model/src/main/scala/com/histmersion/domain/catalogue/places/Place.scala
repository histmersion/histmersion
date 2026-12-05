package com.histmersion.domain.catalogue.places

import com.histmersion.domain.kernel.database.ReadTx
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.kernel.time.{Period, Year}
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

final case class Place(id: Place.Id, label: Place.Label, provenance: Place.Provenance)

object Place:
  type Id = Id.T
  object Id extends Newtype[String, Pure]

  type Label = Label.T
  object Label extends Newtype[String, Pure]

  type Name = Name.T
  object Name extends Newtype[String, Pure]

  enum Provenance derives CanEqual:
    case Curated, Imported

  enum Standing derives CanEqual:
    case Settled, Contested

  final case class Called(id: Id, standing: Standing)

  final case class Relation(child: Id, parent: Id, span: Span)

  final case class Span(start: Option[Year], end: Option[Year]):
    private[places] def meets(period: Period): Boolean =
      start.forall(first => !first.follows(period.end)) && end.forall(last => !period.start.follows(last))

  final case class Scope(reaches: Map[Id, Scope.Reach]):
    def within(asked: Id): Option[Vector[Id]] = reaches.get(asked).map(_.within)

    def labelOf(asked: Id): Option[Label] = reaches.get(asked).map(_.label)

  object Scope:
    def empty: Scope = Scope(Map.empty)

    final case class Reach(place: Id, label: Label, within: Vector[Id])

    trait Repository:
      def scopeOf(asked: Vector[Id], period: Option[Period])(using ReadTx): Either[Problems, Scope]
      def named(parts: Vector[Name])(using ReadTx): Either[Problems, Map[Name, Vector[Id]]]
      def labelled(ids: Vector[Id])(using ReadTx): Either[Problems, Vector[Place]]
      def called(names: Vector[Name])(using ReadTx): Either[Problems, Map[Name, Called]]

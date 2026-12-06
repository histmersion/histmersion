package com.histmersion.domain.catalogue.places

import com.histmersion.domain.kernel.database.ReadTx
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.kernel.time.{Period, Year}
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import java.util.Locale
import scala.math.Ordering.Implicits.infixOrderingOps

final case class Place(id: Place.Id, label: Place.Label, provenance: Place.Provenance)

object Place:
  type Id = Id.T
  object Id extends Newtype[String, Pure]

  type Label = Label.T
  object Label extends Newtype[String, Pure]:
    def caseless: Ordering[Label] = Ordering.by(label => unwrap(label).toLowerCase(Locale.ROOT))

    extension (label: Label)
      private[places] def uncertain: Boolean =
        val trimmed = unwrap(label).trim
        trimmed.startsWith("*") || trimmed.contains("?") || trimmed.toLowerCase(Locale.ROOT).startsWith("withdrawn")

  type Name = Name.T
  object Name extends Newtype[String, Pure]

  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]:
    def region: Kind = Kind("region")
    def polity: Kind = Kind("polity")
    def continent: Kind = Kind("continent")

    extension (kind: Kind) private[places] def rooting: Boolean = kind == region || kind == polity || kind == continent

  enum Provenance derives CanEqual:
    case Curated, Imported

  enum Standing derives CanEqual:
    case Settled, Contested

  enum Withdrawal derives CanEqual:
    case Current, Withdrawn

  enum Rooting derives CanEqual:
    case Eligible, Ineligible

  final case class Called(id: Id, standing: Standing)

  final case class Relation(child: Id, parent: Id, span: Span)

  final case class Span(start: Option[Year], end: Option[Year]):
    private[places] def meets(period: Period): Boolean =
      start.forall(first => !first.follows(period.end)) && end.forall(last => !period.start.follows(last))

  object Span:
    def open: Span = Span(start = None, end = None)

  type Moment = Moment.T
  object Moment extends Newtype[Long, Pure]:
    extension (moment: Moment) def signed: BigInt = BigInt(unwrap(moment))

  final case class Bounds(start: Option[Moment], end: Option[Moment]):
    def closed: Option[(Moment, Moment)] = for
      first <- start
      last <- end
    yield if first <= last then (first, last) else (last, first)

  object Bounds:
    def open: Bounds = Bounds(start = None, end = None)

    def of(span: Span): Bounds =
      Bounds(start = span.start.map(Moment.lift.carried(_)), end = span.end.map(Moment.lift.carried(_)))

  final case class Node(
      id: Id,
      label: Label,
      kind: Kind,
      bounds: Bounds,
      standing: Standing,
      withdrawal: Withdrawal
  ):
    def rooting: Rooting =
      if kind.rooting && withdrawal == Withdrawal.Current && !label.uncertain then Rooting.Eligible
      else Rooting.Ineligible

  final case class Link(child: Id, parent: Id, bounds: Bounds)

  final case class Gazetteer(nodes: Vector[Node], links: Vector[Link])

  object Gazetteer:
    def empty: Gazetteer = Gazetteer(nodes = Vector.empty, links = Vector.empty)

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
      def gazetteer(ids: Vector[Id])(using ReadTx): Either[Problems, Gazetteer]

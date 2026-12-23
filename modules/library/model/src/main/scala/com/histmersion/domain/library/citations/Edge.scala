package com.histmersion.domain.library.citations

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.database.ReadTx
import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.domain.kernel.time.Year
import com.histmersion.domain.library.Citekey
import com.histmersion.kernel.Newtype
import com.histmersion.util.nonempty.NonEmptyVector
import io.github.iltotore.iron.constraint.any.Pure
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Locale

final case class Edge(from: Citekey, to: Citekey, kind: Edge.Kind, creator: Creator, created: Option[Edge.Time])

object Edge:
  enum Kind derives CanEqual:
    case Challenges, Cites, CompilationOf, Confirms, FoundationalFor, References, Refutes, ReviewOf, SupersededBy,
      Supersedes, Updates, Verifies

    def stance: Stance = this match
      case Challenges | Refutes | Updates | SupersededBy => Stance.Disagrees
      case References | Supersedes | Confirms | Cites | FoundationalFor | CompilationOf | ReviewOf | Verifies =>
        Stance.Other

  object Kind:
    given Ordering[Kind] = Ordering.by(_.ordinal)

  enum Stance derives CanEqual:
    case Disagrees, Other

  type Name = Name.T
  object Name extends Newtype[String, Pure]:
    def of(citekey: Citekey): Name = lift.carried(citekey)

    extension (name: Name)
      def trimmed: Name = carry(unwrap(name).trim)
      def present: Option[Name] = Some(unwrap(name).trim).filter(_.nonEmpty).map(carry)
      def citekey: Option[Citekey] = Citekey.lift.parsed(name).toOption
      def target: Option[Citekey] = carry(unwrap(name).trim.toLowerCase(Locale.ROOT)).citekey

  type Time = Time.T
  object Time extends Newtype[Instant, Pure]:
    extension (time: Time) def toTheSecond: Time = carry(unwrap(time).truncatedTo(ChronoUnit.SECONDS))

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    def of(moved: Vector[Moved]): Count = carry(moved.size)

  final case class Unresolved(from: Citekey, to: Name, kind: Kind, creator: Creator)

  object Unresolved:
    def moved(parked: Vector[Unresolved], targets: Map[Citekey, Citekey], creator: Creator, at: Time): Vector[Moved] =
      parked.flatMap(edge =>
        edge.to.target
          .flatMap(targets.get)
          .filter(_ != edge.from)
          .map(to =>
            Moved(
              parked = edge,
              resolved = Edge(from = edge.from, to = to, kind = edge.kind, creator = creator, created = Some(at))
            )
          )
      )

  final case class Moved(parked: Unresolved, resolved: Edge)

  final case class Input(to: Name, kind: Kind, from: Option[Name])

  object Input:
    def outgoing(accepted: Set[Name], inputs: Vector[Input], part: Part): Either[Problems, Vector[Outgoing]] =
      val refused = inputs.collect {
        case Input(to, kind, Some(from)) if !accepted.contains(from) =>
          Problem.StoredOn(from = from, to = to, kind = kind, part = part)
      }
      NonEmptyVector.from(refused).toLeft(inputs.map(input => Outgoing(input.to, input.kind)))

  final case class Outgoing(to: Name, kind: Kind)

  object Outgoing:
    def distinct(citekey: Citekey, itself: Set[Name], wanted: Vector[Outgoing]): Either[Problems, Vector[Outgoing]] =
      if wanted.exists(edge => itself.contains(edge.to)) then Left(NonEmptyVector.one(Problem.ToItself(citekey)))
      else Right(wanted.distinct)

  final case class Wired(resolved: Vector[Edge], parked: Vector[Unresolved]):
    def outgoing: Vector[Outgoing] =
      resolved.map(edge => Outgoing(Name.of(edge.to), edge.kind)) ++ parked.map(edge => Outgoing(edge.to, edge.kind))

    def resolvedOver(edges: Vector[Edge], from: Citekey): Vector[Edge] =
      Wired.kept(existing = edges, wired = resolved)(_.from == from, edge => (edge.to, edge.kind))

    def parkedOver(waiting: Vector[Unresolved], from: Citekey): Vector[Unresolved] =
      Wired.kept(existing = waiting, wired = parked)(_.from == from, edge => (edge.to, edge.kind))

  object Wired:
    def none: Wired = Wired(resolved = Vector.empty, parked = Vector.empty)

    private def kept[E, K](existing: Vector[E], wired: Vector[E])(ours: E -> Boolean, key: E -> K): Vector[E] =
      val wanted = wired.map(key).toSet
      val retained = existing.filter(edge => !ours(edge) || wanted.contains(key(edge)))
      val held = retained.filter(ours).map(key).toSet
      retained ++ wired.filterNot(edge => held.contains(key(edge))).distinctBy(key)

    def settled(
        from: Citekey,
        outgoing: Vector[Outgoing],
        known: Map[Citekey, Citekey],
        creator: Creator,
        at: Time
    ): Wired =
      val placed = outgoing.map(edge =>
        edge.to.citekey.flatMap(known.get) match
          case Some(to) => Left(Edge(from = from, to = to, kind = edge.kind, creator = creator, created = Some(at)))
          case None     => Right(Unresolved(from, edge.to, edge.kind, creator))
      )
      Wired(
        resolved = placed.collect { case Left(edge) => edge }.distinctBy(edge => (edge.to, edge.kind)),
        parked = placed.collect { case Right(edge) => edge }.distinctBy(edge => (edge.to, edge.kind))
      )

  enum Part derives CanEqual:
    case Written, Added, Removed

  enum Problem extends KernelProblem derives CanEqual:
    case StoredOn(from: Name, to: Name, kind: Kind, part: Part)
    case ToItself(citekey: Citekey)

    def outcome: Outcome = this match
      case StoredOn(_, _, _, _) => Outcome.Usage
      case ToItself(_)          => Outcome.Usage

  trait Repository:
    def neighbors(citekey: Citekey, kinds: Set[Kind])(using ReadTx): Either[Problems, Vector[Neighbor]]
    def cited(citekeys: Set[Citekey])(using ReadTx): Either[Problems, Vector[Cited]]
    def touching(citekeys: Set[Citekey])(using ReadTx): Either[Problems, Vector[Cited.Graph.Link]]
    def disagreeing(citekeys: Set[Citekey])(using ReadTx): Either[Problems, Vector[Cited.Graph.Link]]
    def disagreements(about: Option[Citekey], since: Option[Year])(using
        ReadTx
    ): Either[Problems, Vector[Contradiction]]
    def disputed(using ReadTx): Either[Problems, Vector[Contradiction]]

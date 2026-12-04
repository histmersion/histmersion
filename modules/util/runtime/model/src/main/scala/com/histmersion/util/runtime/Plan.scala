package com.histmersion.util.runtime

import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.kernel.Newtype
import com.histmersion.util.nonempty.NonEmptyVector
import io.github.iltotore.iron.constraint.any.Pure
import scala.annotation.tailrec

final case class Plan(nodes: Vector[Plan.Node]):
  import Plan.*

  def order: Either[Problems, Vector[Name]] =
    val names = nodes.map(_.name)
    val known = names.toSet
    val duplicates = names.diff(names.distinct).distinct.map(Problem.Duplicate(_))
    val unknown = nodes.flatMap(node =>
      node.dependencies
        .filterNot(known.contains)
        .map(dependency => Problem.Unknown(dependency = dependency, of = node.name))
    )
    NonEmptyVector.from[KernelProblem](duplicates ++ unknown) match
      case Some(problems) => Left(problems)
      case None           => sorted(waiting = nodes, done = Vector.empty)

  def plan(changed: Set[Key]): Either[Problems, Vector[Name]] =
    order.map { ordered =>
      val touched = nodes.filter(_.keys.exists(key => changed.exists(_.overlaps(key)))).map(_.name).toSet
      val rebuilt = dependents(touched)
      ordered.filter(rebuilt.contains)
    }

  @tailrec private def dependents(reached: Set[Name]): Set[Name] =
    val more = nodes.filter(node => !reached(node.name) && node.dependencies.exists(reached)).map(_.name)
    if more.isEmpty then reached else dependents(reached ++ more)

  @tailrec private def sorted(waiting: Vector[Node], done: Vector[Name]): Either[Problems, Vector[Name]] =
    waiting match
      case first +: _ =>
        val built = done.toSet
        waiting.find(_.dependencies.forall(built)) match
          case Some(ready) => sorted(waiting = waiting.filterNot(_.name == ready.name), done = done :+ ready.name)
          case None        => Left(NonEmptyVector.one(Problem.Cycle(cycle(first = first, waiting = waiting))))
      case _ => Right(done)

  private def cycle(first: Node, waiting: Vector[Node]): NonEmptyVector[Name] =
    val stuck = waiting.map(node => node.name -> node).toMap
    def ending(path: Vector[Name], at: Name): NonEmptyVector[Name] =
      NonEmptyVector.from(path).fold(NonEmptyVector.one(at))(_.appended(at))
    @tailrec def walk(at: Node, path: Vector[Name]): NonEmptyVector[Name] =
      val seen = path.indexOf(at.name)
      if seen >= 0 then ending(path = path.drop(seen), at = at.name)
      else
        at.dependencies.flatMap(stuck.get).headOption match
          case Some(next) => walk(next, path :+ at.name)
          case None       => ending(path = path, at = at.name)
    walk(first, Vector.empty)

object Plan:
  final case class Node(name: Name, dependencies: Vector[Name], keys: Vector[Key])

  type Name = Name.T
  object Name extends Newtype[String, Pure]

  type Key = Key.T
  object Key extends Newtype[String, Pure]:
    extension (changed: Key)
      private[runtime] def overlaps(declared: Key): Boolean =
        val one = unwrap(changed)
        val other = unwrap(declared)
        one == other || one.startsWith(s"$other.") || other.startsWith(s"$one.")

  enum Problem extends KernelProblem derives CanEqual:
    case Duplicate(node: Name)
    case Unknown(dependency: Name, of: Name)
    case Cycle(path: NonEmptyVector[Name])

    def outcome: Outcome = this match
      case Duplicate(_)  => Outcome.Fault
      case Unknown(_, _) => Outcome.Fault
      case Cycle(_)      => Outcome.Fault

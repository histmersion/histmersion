package com.histmersion
package util.data.mirror

import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import kernel.Newtype
import util.nonempty.NonEmptyVector
import util.storage.Key

import io.github.iltotore.iron.constraint.any.Pure

final case class Export(name: Export.Name, placement: Export.Placement) derives CanEqual:
  def file(listed: Export.Listed): Either[Problems, Key] =
    for
      directory <- placement match
        case Export.Placement.InDirectory(directory) => Right(directory)
        case Export.Placement.ByType                 =>
          listed.directory.toRight(NonEmptyVector.one(Export.Problem.Unplaced(name, listed.record)))
      folder <- Export.Directory
        .key(directory)
        .left
        .map(_ => NonEmptyVector.one(Export.Problem.Unsafe(name, directory)))
      note <- Export.Record
        .note(listed.record)
        .toRight(NonEmptyVector.one(Export.Problem.Unnamed(name, listed.record)))
    yield folder / note

  def retired(record: Export.Record): Either[Problems, Option[Key]] = placement match
    case Export.Placement.InDirectory(directory) => file(Export.Listed(record, Some(directory))).map(Some(_))
    case Export.Placement.ByType                 => Right(None)

object Export:
  type Name = Name.T
  object Name extends Newtype[String, Pure]

  type Directory = Directory.T
  object Directory extends Newtype[String, Pure]:
    private[mirror] def key(directory: Directory): Either[Unit, Key] =
      Key.lift.parsed(directory).left.map(_ => ()).filterOrElse(_.segments.size == 1, ())

  type Record = Record.T
  object Record extends Newtype[String, Pure]:
    private[mirror] def note(record: Record): Option[Key] =
      Key.lift
        .parsed(carry(unwrap(record) + ".md"))
        .toOption
        .filter(key => key.segments.size == 1 && unwrap(record).trim.nonEmpty)

  final case class Listed(record: Record, directory: Option[Directory]) derives CanEqual

  enum Placement derives CanEqual:
    case InDirectory(directory: Directory)
    case ByType

  enum Problem extends KernelProblem derives CanEqual:
    case Unplaced(name: Name, record: Record)
    case Unsafe(name: Name, directory: Directory)
    case Unnamed(name: Name, record: Record)
    case Unregistered(name: Name)
    def outcome: Outcome = this match
      case Unregistered(_)                               => Outcome.NotFound
      case Unplaced(_, _) | Unsafe(_, _) | Unnamed(_, _) => Outcome.Fault

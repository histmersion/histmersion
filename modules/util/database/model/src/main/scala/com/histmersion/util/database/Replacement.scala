package com.histmersion
package util.database

import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.string.Match

object Replacement:
  type Name = Name.T
  object Name extends Newtype[String, Match["[A-Za-z_][A-Za-z0-9_]{0,62}"]]:
    private val test = "_test"
    private val limit = 63
    private[database] def text(name: Name): String = unwrap(name)
    def of(url: DatabaseSettings.Url): Either[Problems, Name] =
      PgTarget
        .database(url)
        .flatMap(name =>
          refine(PgTarget.Argument.text(name)).left.map(_ => NonEmptyVector.one(Refused.UnsupportedName))
        )
    def role(live: Name, role: Role): Name =
      val text = unwrap(live)
      val suffix = if text.endsWith(test) then test else ""
      val stem = text.dropRight(suffix.length)
      val marker = role match
        case Role.Scratch  => "_restoring"
        case Role.Replaced => "_replaced"
      refine(stem.take(limit - marker.length - suffix.length) + marker + suffix)
        .fold(refusal => throw IllegalStateException(refusal.toString), identity)

  enum Role derives CanEqual:
    case Scratch, Replaced

  final case class Names private (live: Name, scratch: Name, replaced: Name) derives CanEqual
  object Names:
    def of(live: Name): Names =
      Names(live = live, scratch = Name.role(live, Role.Scratch), replaced = Name.role(live, Role.Replaced))

  type Toc = Toc.T
  object Toc extends Newtype[String, Pure]:
    private[Replacement] def text(toc: Toc): String = unwrap(toc)

  type Entry = Entry.T
  object Entry extends Newtype[String, Pure]:
    private[database] def text(entry: Entry): String = unwrap(entry)
    private[Replacement] def of(text: String): Entry = carry(text)

  final case class Objects(tables: Vector[Entry], indexes: Vector[Entry], constraints: Vector[Entry]) derives CanEqual
  object Objects:
    def listed(toc: Toc): Objects =
      val found = Toc
        .text(toc)
        .linesIterator
        .map(_.trim)
        .filter(line => line.nonEmpty && !line.startsWith(";"))
        .flatMap(entry)
        .toVector
      Objects(
        tables = found.collect { case (Kind.Table, name) => name }.distinct,
        indexes = found.collect { case (Kind.Index, name) => name }.distinct,
        constraints = found.collect { case (Kind.Constraint, name) => name }.distinct
      )

    private enum Kind derives CanEqual:
      case Table, Index, Constraint

    private def entry(line: String): Option[(Kind, Entry)] =
      line.dropWhile(_ != ';').drop(1).trim.split(" ", 3).toVector match
        case Vector(_, _, described) =>
          described.split(" ").toVector match
            case "TABLE" +: "DATA" +: _                         => None
            case "TABLE" +: "public" +: name +: _               => Some(Kind.Table -> Entry.of(name))
            case "INDEX" +: "public" +: name +: _               => Some(Kind.Index -> Entry.of(name))
            case "CONSTRAINT" +: "public" +: table +: name +: _ => Some(Kind.Constraint -> Entry.of(s"$table.$name"))
            case "FK" +: "CONSTRAINT" +: "public" +: table +: name +: _ =>
              Some(Kind.Constraint -> Entry.of(s"$table.$name"))
            case _ => None
        case _ => None

  enum Refused extends Problem derives CanEqual:
    case UnsupportedName
    case Occupied(name: Name)
    case Incomplete(missing: Vector[Entry])
    case SchemaAhead(found: Schema.Version, known: Schema.Version)
    def outcome: Outcome = this match
      case UnsupportedName   => Outcome.Usage
      case Occupied(_)       => Outcome.Conflict
      case Incomplete(_)     => Outcome.Fault
      case SchemaAhead(_, _) => Outcome.Refused

package com.histmersion.domain.personal.stored

import com.histmersion.domain.kernel.problem.{Problem, Problems}
import com.histmersion.util.database.{DatabaseProblem, Schema}
import com.histmersion.util.nonempty.NonEmptyVector

enum Malformed derives CanEqual:
  case UnknownKind, MissingKey, MissingPoint, MissingPeriod, HalfPoint, HalfPeriod, EndsBeforeStart, NotAnItem,
    UnreadableCreator, UnknownOwner, UntidyBody

  def column: Schema.Column = this match
    case UnknownOwner                                 => Schema.Column("user_id")
    case UntidyBody                                   => Schema.Column("body")
    case UnknownKind | NotAnItem                      => Schema.Column("target_kind")
    case MissingKey                                   => Schema.Column("target_id")
    case MissingPoint | HalfPoint                     => Schema.Column("lat")
    case MissingPeriod | HalfPeriod | EndsBeforeStart => Schema.Column("period_start")
    case UnreadableCreator                            => Schema.Column("creator")

object Malformed:
  def decoded[A](table: Schema.Table, read: Vector[Either[Malformed, A]]): Either[Problems, Vector[A]] =
    val unreadable: Vector[Problem] = read.collect { case Left(malformed) =>
      DatabaseProblem.Unreadable(table = table, column = malformed.column)
    }
    NonEmptyVector.from(unreadable).toLeft(read.collect { case Right(model) => model })

package com.histmersion
package domain.catalogue.periods.stored

import domain.kernel.problem.{Problem, Problems}
import util.database.{DatabaseProblem, Schema}
import util.nonempty.NonEmptyVector

enum MalformedPeriodRow derives CanEqual:
  case UnknownPreset, UnknownDataset, UnknownPeriod

  def column: Schema.Column = this match
    case UnknownPreset  => Schema.Column("preset")
    case UnknownDataset => Schema.Column("dataset")
    case UnknownPeriod  => Schema.Column("period")

object MalformedPeriodRow:
  def decoded[A](table: Schema.Table, read: Vector[Either[MalformedPeriodRow, A]]): Either[Problems, Vector[A]] =
    val unreadable: Vector[Problem] = read.collect { case Left(malformed) =>
      DatabaseProblem.Unreadable(table = table, column = malformed.column)
    }
    NonEmptyVector.from(unreadable).toLeft(read.collect { case Right(model) => model })

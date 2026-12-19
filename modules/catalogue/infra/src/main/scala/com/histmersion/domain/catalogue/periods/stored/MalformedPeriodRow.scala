package com.histmersion
package domain.catalogue.periods.stored

import domain.kernel.problem.{Problem, Problems}
import util.database.{DatabaseProblem, Schema}
import util.nonempty.NonEmptyVector

enum MalformedPeriodRow derives CanEqual:
  case UnknownPreset, UnknownDataset, UnknownPeriod, UncorrectedPeriod

  def column: Schema.Column = this match
    case UnknownPreset                     => Schema.Column("preset")
    case UnknownDataset                    => Schema.Column("dataset")
    case UnknownPeriod | UncorrectedPeriod => Schema.Column("period")

  def problem(table: Schema.Table): Problem = this match
    case UncorrectedPeriod => DatabaseProblem.UncorrectedSpan(table = table, column = column)
    case UnknownPreset | UnknownDataset | UnknownPeriod => DatabaseProblem.Unreadable(table = table, column = column)

object MalformedPeriodRow:
  def decoded[A](table: Schema.Table, read: Vector[Either[MalformedPeriodRow, A]]): Either[Problems, Vector[A]] =
    val unreadable: Vector[Problem] = read.collect { case Left(malformed) => malformed.problem(table) }
    NonEmptyVector.from(unreadable).toLeft(read.collect { case Right(model) => model })

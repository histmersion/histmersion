package com.histmersion
package domain.media.imports.stored

import domain.kernel.problem.{Problem, Problems}
import domain.media.assets.{Asset, PictureTarget}
import domain.media.imports.ImportCheck
import util.database.{DatabaseProblem, Schema}
import util.nonempty.NonEmptyVector

import io.scalaland.chimney.dsl.*

final private[imports] case class ImportCheckRow(columns: ImportCheckRow.Columns):
  def decoded: Either[Schema.Column, ImportCheck] =
    PictureTarget
      .from(columns._1._2, columns._1._3)
      .toRight(Schema.Column("target_type"))
      .map(target =>
        this
          .into[ImportCheck]
          .withFieldConst(_.target, target)
          .withFieldComputed(_.provider, _.columns._1._1)
          .withFieldComputed(_.checked, _.columns._2._1)
          .withFieldComputed(_.found, _.columns._2._2)
          .withFieldComputed(_.qid, _.columns._2._3)
          .transform
      )

private[imports] object ImportCheckRow:
  type Columns = (
      (Asset.Provider, String, PictureTarget.Id),
      (Asset.Time, ImportCheck.Count, Option[ImportCheck.Qid])
  )

  def decoded(rows: Vector[Columns]): Either[Problems, Vector[ImportCheck]] =
    val read = rows.map(row => ImportCheckRow(row).decoded)
    val problems: Vector[Problem] = read.collect { case Left(column) =>
      DatabaseProblem.Unreadable(table = Schema.Table("media_checks"), column = column)
    }
    NonEmptyVector.from(problems).toLeft(read.collect { case Right(check) => check })

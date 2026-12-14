package com.histmersion
package domain.library.sources

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import domain.kernel.rights.Licence
import domain.library.Citekey
import domain.media.assets.Asset
import domain.media.figures.FigureService
import kernel.boundary.db.NewtypeDb.given
import util.database.Sql.rows

import com.augustnagro.magnum.sql
import io.scalaland.chimney.dsl.*

final class PostgresFigureSources extends FigureService.Sources:
  def licences(using ReadTx): Either[Problems, Vector[FigureService.SourceLicence]] =
    sql"SELECT citekey, license FROM sources WHERE license IS NOT NULL AND btrim(license) <> '' ORDER BY citekey COLLATE \"C\""
      .query[(Citekey, Licence.Statement)]
      .rows
      .map(_.map { case (source, licence) =>
        (Asset.Source.lift.carried(source), licence).transformInto[FigureService.SourceLicence]
      })

  def locked(using WriteTx): Either[Problems, Vector[FigureService.SourceLicence]] =
    sql"SELECT citekey, license FROM sources WHERE license IS NOT NULL AND btrim(license) <> '' ORDER BY citekey COLLATE \"C\" FOR SHARE"
      .query[(Citekey, Licence.Statement)]
      .rows
      .map(_.map { case (source, licence) =>
        (Asset.Source.lift.carried(source), licence).transformInto[FigureService.SourceLicence]
      })

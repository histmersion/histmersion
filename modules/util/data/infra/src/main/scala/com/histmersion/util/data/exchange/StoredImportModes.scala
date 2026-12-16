package com.histmersion
package util.data.exchange

import domain.kernel.database.WriteTx
import domain.kernel.problem.Problems
import kernel.Newtype
import kernel.boundary.db.NewtypeDb.given
import util.database.Sql.rows

import com.augustnagro.magnum.sql
import io.github.iltotore.iron.constraint.any.Pure

final class StoredImportModes extends ImportBindings.Modes:
  def set(stage: Entry.Stage)(using WriteTx): Either[Problems, Unit] =
    val flag = stage match
      case Entry.Stage.Rows | Entry.Stage.AfterBlobs => StoredImportModes.Flag("on")
      case Entry.Stage.Derived                       => StoredImportModes.Flag("off")
    sql"SELECT set_config('histmersion.importing', $flag, true)".query[StoredImportModes.Flag].rows.map(_ => ())

object StoredImportModes:
  private type Flag = Flag.T
  private object Flag extends Newtype[String, Pure]

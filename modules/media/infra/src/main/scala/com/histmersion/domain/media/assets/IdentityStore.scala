package com.histmersion
package domain.media.assets

import domain.kernel.database.{ReadTx, Transactor}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.UuidArrayDb.given
import util.database.Sql.rows
import util.identity.Record

import com.augustnagro.magnum.sql

object IdentityStore:
  def apply(transactor: Transactor, records: Record.Repository): IdentityService =
    IdentityService(transactor, Repository(records))

  final private class Repository(records: Record.Repository) extends IdentityService.Repository:
    def known(uids: Set[Id[Record]])(using ReadTx): Either[Problems, Vector[Asset.Identity]] =
      val asked = uids.toVector
      sql"SELECT uid, name, caption FROM assets WHERE uid = ANY($asked::uuid[]) ORDER BY uid"
        .query[(Id[Record], Name, Option[Asset.Caption])]
        .rows
        .map(_.map((uid, name, caption) => Asset.Identity(uid, name, caption)))

    def fates(uids: Set[Id[Record]])(using ReadTx): Either[Problems, Record.Fates] = records.fates(uids)

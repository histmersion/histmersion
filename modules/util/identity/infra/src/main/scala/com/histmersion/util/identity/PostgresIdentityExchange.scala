package com.histmersion
package util.identity

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.database.Sql.{rows, written}
import util.identity.stored.{AliasRow, RemovedAliasRow, TombstoneRow}

import com.augustnagro.magnum.sql

final class PostgresIdentityExchange extends IdentityExchange.Repository:
  def snapshot(since: Option[Record.Time])(using ReadTx): Either[Problems, IdentityExchange.State] =
    for
      tombstones <-
        sql"${TombstoneRow.selected} WHERE ($since::timestamptz IS NULL OR deleted_at > $since) ORDER BY uid"
          .query[TombstoneRow]
          .rows
      aliases <- sql"${AliasRow.selected} WHERE ($since::timestamptz IS NULL OR created_at > $since) ORDER BY alias_uid"
        .query[AliasRow]
        .rows
      removed <-
        sql"${RemovedAliasRow.selected} WHERE ($since::timestamptz IS NULL OR deleted_at > $since) ORDER BY alias COLLATE \"C\""
          .query[RemovedAliasRow]
          .rows
    yield IdentityExchange.State(tombstones.map(_.tombstone), aliases.map(_.alias), removed.map(_.removed))

  def bury(value: Tombstone)(using WriteTx): Either[Problems, Unit] =
    val _ =
      sql"""INSERT INTO tombstones (uid, kind, origin, deleted_at) VALUES (${value.record}, ${value.kind}, ${value.origin}, ${value.deleted})
      ON CONFLICT (uid) DO UPDATE SET deleted_at = EXCLUDED.deleted_at""".update.written
    Right(())

  def revive(uid: Id[Record])(using WriteTx): Either[Problems, Unit] =
    val _ = sql"DELETE FROM tombstones WHERE uid = $uid".update.written
    Right(())

  def redirect(value: Alias)(using WriteTx): Either[Problems, Unit] =
    val _ = sql"""INSERT INTO uid_aliases (alias_uid, uid, kind, merge_id, created_at)
      VALUES (${value.retired}, ${value.current}, ${value.kind}, ${value.merge}, ${value.created}) ON CONFLICT (alias_uid) DO NOTHING""".update.written
    Right(())

  def removeAlias(value: Alias.Removed)(using WriteTx): Either[Problems, Unit] =
    val _ = sql"""INSERT INTO alias_tombstones (alias, source_uid, origin, deleted_at)
      VALUES (${value.name}, ${value.record}, ${value.origin}, ${value.deleted})
      ON CONFLICT (alias) DO UPDATE SET source_uid = EXCLUDED.source_uid, deleted_at = EXCLUDED.deleted_at""".update.written
    Right(())

  def reviveAlias(name: Alias.Name)(using WriteTx): Either[Problems, Unit] =
    val _ = sql"DELETE FROM alias_tombstones WHERE alias = $name".update.written
    Right(())

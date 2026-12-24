package com.histmersion
package domain.media.imports

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import domain.media.assets.Asset
import domain.media.imports.stored.ImportCheckRow
import kernel.boundary.db.NewtypeDb.given
import util.database.Sql.{rows, written}

import com.augustnagro.magnum.sql

final private[imports] class ImportRepo extends ImportCheck.Repository:
  def checks(provider: Asset.Provider)(using ReadTx): Either[Problems, Vector[ImportCheck]] =
    sql"""SELECT provider, target_type, target_id, checked_at, found, qid FROM media_checks
        WHERE provider = $provider ORDER BY target_type COLLATE "C", target_id COLLATE "C""""
      .query[ImportCheckRow.Columns]
      .rows
      .flatMap(ImportCheckRow.decoded)

  def providers(using ReadTx): Either[Problems, Vector[(Asset.Provider, ImportCheck.Targets)]] =
    sql"""SELECT provider, count(*)::bigint FROM media_checks GROUP BY provider ORDER BY provider COLLATE "C""""
      .query[(Asset.Provider, Long)]
      .rows
      .map(_.map((provider, n) => provider -> ImportCheck.Targets.counted(n)))

  def record(check: ImportCheck)(using WriteTx): Either[Problems, Unit] =
    val _ = sql"""INSERT INTO media_checks (provider, target_type, target_id, checked_at, found, qid)
        VALUES (${check.provider}, ${check.target.word}, ${check.target.key}, ${check.checked}, ${check.found}, ${check.qid})
        ON CONFLICT (provider, target_type, target_id) DO UPDATE SET
          checked_at = EXCLUDED.checked_at, found = EXCLUDED.found,
          qid = coalesce(EXCLUDED.qid, media_checks.qid)""".update.written
    Right(())

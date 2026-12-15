package com.histmersion
package domain.media.assets

import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.database.Sql.rows

import com.augustnagro.magnum.sql

final class PostgresLicenceCheck extends LicenceCheck.Repository:
  def gaps(using ReadTx): Either[Problems, Vector[LicenceCheck.Gap]] =
    sql"""SELECT coalesce(a.citekey || '/' || a.name, 'media:' || a.uid::text),
      concat_ws(' · ', CASE WHEN coalesce(btrim(a.license), '') = ''
        AND coalesce(a.provider, '') NOT IN ('calibre', 'open-library') THEN 'no licence' END,
        CASE WHEN a.provider IS NOT NULL AND coalesce(btrim(a.credit), '') = '' THEN 'no credit line' END,
        coalesce(a.provider || ' ' || a.provider_key, a.mime))
      FROM assets a WHERE (coalesce(btrim(a.license), '') = '' AND coalesce(a.provider, '') NOT IN ('calibre', 'open-library'))
        OR (a.provider IS NOT NULL AND coalesce(btrim(a.credit), '') = '')
      ORDER BY a.provider COLLATE "C" NULLS LAST,
        coalesce(a.citekey || '/' || a.name, 'media:' || a.uid::text) COLLATE "C", a.uid"""
      .query[(LicenceCheck.Item, LicenceCheck.Detail)]
      .rows
      .map(_.map((item, detail) => LicenceCheck.Gap(item, detail)))

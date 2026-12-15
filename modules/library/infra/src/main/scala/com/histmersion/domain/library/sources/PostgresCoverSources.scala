package com.histmersion
package domain.library.sources

import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import domain.media.assets.Asset
import domain.media.covers.{CoverCandidates, CoverChoice}
import kernel.boundary.db.NewtypeDb.given
import util.database.Sql.rows

import com.augustnagro.magnum.sql
import io.scalaland.chimney.dsl.*

final class PostgresCoverSources extends CoverCandidates.Sources:
  def keys(only: Option[Asset.Source])(using ReadTx): Either[Problems, Vector[CoverCandidates.Keys]] =
    sql"""SELECT s.citekey,
      (SELECT min(i.value COLLATE "C") FROM source_identifiers i WHERE i.source_uid = s.uid AND i.scheme = 'isbn'),
      (SELECT min(i.value COLLATE "C") FROM source_identifiers i WHERE i.source_uid = s.uid AND i.scheme = 'oclc'),
      s.calibre_id
      FROM sources s WHERE ($only::text IS NULL OR s.citekey = $only::text)
      ORDER BY s.citekey COLLATE "C"
      """
      .query[(Asset.Source, Option[CoverChoice.Isbn], Option[CoverChoice.Oclc], Option[CoverCandidates.Calibre])]
      .rows
      .map(_.map(_.transformInto[CoverCandidates.Keys]))

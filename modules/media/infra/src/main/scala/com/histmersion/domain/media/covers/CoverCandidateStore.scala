package com.histmersion
package domain.media.covers

import domain.kernel.database.{ReadTx, Transactor}
import domain.kernel.problem.Problems
import domain.media.assets.Asset
import kernel.boundary.db.NewtypeDb.given
import util.database.SharedTransactor
import util.database.Sql.rows

import com.augustnagro.magnum.sql

object CoverCandidateStore:
  def apply(transactor: Transactor & SharedTransactor, sources: CoverCandidates.Sources): CoverCandidates =
    CoverCandidates(transactor, Repository(), sources)

  final private class Repository extends CoverCandidates.Repository:
    def snapshot(only: Option[Asset.Source])(using ReadTx): Either[Problems, CoverCandidates.Snapshot] =
      for
        figures <- sql"""SELECT DISTINCT citekey COLLATE "C" FROM assets
          WHERE citekey IS NOT NULL AND mime LIKE 'image/%' AND ($only::text IS NULL OR citekey = $only::text)
          ORDER BY citekey COLLATE "C"
          """.query[Asset.Source].rows
        covers <- sql"""SELECT DISTINCT target_id COLLATE "C" FROM media_links
          WHERE target_type = 'source' AND role = 'cover' AND ($only::text IS NULL OR target_id = $only::text)
          ORDER BY target_id COLLATE "C"
          """.query[Asset.Source].rows
        illustrations <- sql"""SELECT DISTINCT target_id COLLATE "C" FROM media_links
          WHERE target_type = 'source' AND role = 'illustration' AND ($only::text IS NULL OR target_id = $only::text)
          ORDER BY target_id COLLATE "C"
          """.query[Asset.Source].rows
        checked <- sql"""SELECT target_id FROM media_checks WHERE provider = 'open-library' AND target_type = 'source'
          AND ($only::text IS NULL OR target_id = $only::text) ORDER BY target_id COLLATE "C"
          """
          .query[Asset.Source]
          .rows
      yield CoverCandidates.Snapshot(figures.toSet, covers.toSet, illustrations.toSet, checked.toSet)

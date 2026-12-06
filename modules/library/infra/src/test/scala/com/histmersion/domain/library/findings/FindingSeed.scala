package com.histmersion.domain.library.findings

import com.augustnagro.magnum.sql
import com.histmersion.domain.kernel.database.WriteTx
import com.histmersion.domain.library.LibraryState
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.kernel.boundary.db.PeriodDb.given
import com.histmersion.kernel.boundary.db.TextArrayDb.given
import com.histmersion.util.database.Sql.written
import com.histmersion.util.database.stored.StoredCreator

object FindingSeed:
  def written(library: LibraryState)(using WriteTx): Int = library.findings.map(inserted).sum

  private def inserted(finding: Finding)(using WriteTx): Int =
    val latitude = finding.point.map(_.latitude)
    val longitude = finding.point.map(_.longitude)
    sql"""INSERT INTO findings (id, uid, citekey, claim, region_name, geom, period, period_name, tags, confidence,
                                significance, creator, created_at, updated_at, origin)
          VALUES (${finding.id}, ${finding.uid}, ${finding.citekey}, ${finding.claim}, ${finding.region},
                  CASE WHEN $latitude::float8 IS NULL THEN NULL
                       ELSE ST_SetSRID(ST_MakePoint($longitude::float8, $latitude::float8), 4326) END,
                  ${finding.period}, ${finding.periodName}, ${finding.tags},
                  ${finding.confidence.map(confidence)}, ${finding.significance.map(significance)},
                  ${StoredCreator.written(finding.creator)}::jsonb, ${finding.created}, ${finding.updated},
                  ${finding.origin})""".update.written

  def confidence(value: Finding.Confidence): String = value match
    case Finding.Confidence.High      => "high"
    case Finding.Confidence.Medium    => "medium"
    case Finding.Confidence.Low       => "low"
    case Finding.Confidence.Contested => "contested"

  def significance(value: Finding.Significance): String = value match
    case Finding.Significance.Mention      => "mention"
    case Finding.Significance.Discussion   => "discussion"
    case Finding.Significance.Analysis     => "analysis"
    case Finding.Significance.PrimaryTopic => "primary_topic"

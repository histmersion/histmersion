package com.histmersion.domain.library.checks

import com.augustnagro.magnum.sql
import com.histmersion.domain.kernel.database.ReadTx
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.citations.stored.EdgeRow
import com.histmersion.domain.library.findings.stored.FindingRow
import com.histmersion.domain.library.sources.stored.SourceRow
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.Schema
import com.histmersion.util.database.Sql.rows

final class PostgresCheckRepository extends Check.Repository:
  def shelf(using ReadTx): Either[Problems, Shelf] =
    for
      sources <- SourceRow.selected
        .query[SourceRow]
        .rows
        .flatMap(found => SourceRow.decoded(found.map(_.source)))
      findings <- FindingRow.selected
        .query[FindingRow]
        .rows
        .flatMap(found => FindingRow.decoded(found.map(_.finding)))
      edges <- sql"SELECT src, dst, kind, creator::text, created_at FROM edges"
        .query[EdgeRow]
        .rows
        .flatMap(found => EdgeRow.decoded(Schema.Table("edges"), found.map(_.edge)))
      parked <- sql"SELECT src, dst, kind, creator::text, NULL::timestamptz FROM unresolved_edges"
        .query[EdgeRow]
        .rows
        .flatMap(found => EdgeRow.decoded(Schema.Table("unresolved_edges"), found.map(_.parked)))
      scans <- sql"""SELECT s.citekey, length(s.ocr_markdown),
                            (SELECT count(*)::int FROM source_chunks c WHERE c.citekey = s.citekey),
                            (SELECT count(*)::int
                               FROM regexp_matches(s.ocr_markdown, '!\\[[^\\]]*\\]\\([^)]*figures/', 'g'))
                       FROM sources s
                      WHERE s.ocr_markdown IS NOT NULL"""
        .query[(Citekey, Check.Count, Check.Count, Check.Count)]
        .rows
    yield Shelf(
      sources = sources,
      findings = findings,
      edges = edges,
      parked = parked,
      scans = scans.map((citekey, chars, chunks, figures) => Check.Scanned(citekey, chars, chunks, figures))
    )

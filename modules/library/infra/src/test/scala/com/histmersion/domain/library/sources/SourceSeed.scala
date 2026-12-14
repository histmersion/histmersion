package com.histmersion
package domain.library.sources

import domain.kernel.database.WriteTx
import domain.kernel.entity.Id
import domain.library.{Citekey, LibraryState}
import domain.library.citations.Edge
import domain.library.citations.stored.KindWord
import domain.library.sources.stored.SourceRow
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.PeriodDb.given
import kernel.boundary.db.TextArrayDb.given
import util.database.Sql.written
import util.database.stored.StoredCreator
import util.identity.Record

import com.augustnagro.magnum.sql

object SourceSeed:
  def written(library: LibraryState)(using WriteTx): Int =
    library.sources.values.toVector.map(inserted).sum +
      library.renamed.toVector.map((former, current) => renamed(former = former, current = current)).sum +
      library.bodies.toVector.flatMap((citekey, body) => body.chunks.map(chunk => chunked(citekey, chunk))).sum +
      library.scans.toVector.map((citekey, scan) => scanned(citekey = citekey, scan = scan)).sum +
      library.edges.map(edged).sum +
      library.unresolved.map(parked).sum +
      library.isbns.toVector
        .flatMap((uid: Id[Record], values: Vector[Source.Isbn]) =>
          values.distinct.map(value =>
            sql"INSERT INTO source_identifiers (source_uid, scheme, value) VALUES ($uid, 'isbn', $value)".update.written
          )
        )
        .sum +
      library.oclcs.toVector
        .flatMap((uid: Id[Record], values: Vector[Source.Oclc]) =>
          values.distinct.map(value =>
            sql"INSERT INTO source_identifiers (source_uid, scheme, value) VALUES ($uid, 'oclc', $value)".update.written
          )
        )
        .sum

  private def edged(edge: Edge)(using WriteTx): Int =
    sql"""INSERT INTO edges (src, dst, kind, creator, created_at)
          VALUES (${edge.from}, ${edge.to}, ${KindWord.of(edge.kind)},
                  ${StoredCreator.written(edge.creator)}::jsonb, ${edge.created})""".update.written

  private def parked(edge: Edge.Unresolved)(using WriteTx): Int =
    sql"""INSERT INTO unresolved_edges (src, dst, kind, creator)
          VALUES (${edge.from}, ${edge.to}, ${KindWord.of(edge.kind)},
                  ${StoredCreator.written(edge.creator)}::jsonb)""".update.written

  private def chunked(citekey: Citekey, chunk: Body.Chunk)(using WriteTx): Int =
    sql"""INSERT INTO source_chunks (citekey, ord, heading, body)
          VALUES ($citekey, ${chunk.ord}, ${chunk.heading}, ${chunk.text})""".update.written

  private def inserted(source: Source)(using WriteTx): Int =
    sql"""INSERT INTO sources (citekey, uid, title, authors, doi, year, venue, status, topics, regions, tags, period,
                               cited_by_count, influential_citations, summary, notes, source, calibre_id, sha256, license,
                               added_date, updated_at, creator, origin)
          VALUES (${source.citekey}, ${source.uid}, ${source.title}, ${source.authors}, ${source.doi}, ${source.year},
                  ${source.venue}, ${SourceRow.word(
        source.status
      )}, ${source.topics}, ${source.regions}, ${source.tags},
                  ${source.period}, ${source.citedBy}, ${source.influential}, ${source.summary}, ${source.notes},
                  ${source.provenance}, ${source.calibre}, ${source.sha256}, ${source.licence}, ${source.added},
                  ${source.updated}, ${StoredCreator.written(
        source.creator
      )}::jsonb, ${source.origin})""".update.written

  private def scanned(citekey: Citekey, scan: Body.Text)(using WriteTx): Int =
    sql"UPDATE sources SET ocr_markdown = $scan WHERE citekey = $citekey".update.written

  private def renamed(former: Citekey, current: Citekey)(using WriteTx): Int =
    sql"INSERT INTO source_aliases (alias, citekey) VALUES ($former, $current)".update.written

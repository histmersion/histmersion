package com.histmersion.domain.library.sources

import com.augustnagro.magnum.sql
import com.histmersion.domain.kernel.database.{ReadTx, WriteTx}
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.paging.Paging
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.citations.Edge
import com.histmersion.domain.library.citations.stored.KindWord
import com.histmersion.domain.library.findings.Finding
import com.histmersion.domain.library.findings.stored.FindingRow
import com.histmersion.domain.library.sources.stored.SourceRow
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.kernel.boundary.db.PeriodDb.given
import com.histmersion.util.database.Sql.written
import com.histmersion.util.database.stored.StoredCreator
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.kernel.boundary.db.TextArrayDb.given
import com.histmersion.kernel.boundary.db.UuidArrayDb.given
import com.histmersion.util.identity.Record
import com.histmersion.util.database.Sql.rows

final class PostgresSourceRepository extends Source.Repository:
  def find(citekey: Citekey)(using ReadTx): Either[Problems, Option[Source]] =
    sql"${SourceRow.selected} WHERE citekey = $citekey"
      .query[SourceRow]
      .rows
      .flatMap(found => SourceRow.decoded(found.map(_.source)))
      .map(_.headOption)

  def body(citekey: Citekey)(using ReadTx): Either[Problems, Body] =
    sql"SELECT ord, heading, body FROM source_chunks WHERE citekey = $citekey ORDER BY ord"
      .query[(Body.Chunk.Ord, Option[Body.Heading], Body.Text)]
      .rows
      .flatMap { chunks =>
        if chunks.nonEmpty then Right(Body(chunks.map((ord, heading, text) => Body.Chunk(ord, heading, text))))
        else
          sql"SELECT ocr_markdown FROM sources WHERE citekey = $citekey"
            .query[Option[Body.Text]]
            .rows
            .map(_.headOption.flatten.fold(Body.empty)(Body.whole))
      }

  def scan(citekey: Citekey)(using ReadTx): Either[Problems, Option[Body.Text]] =
    sql"SELECT ocr_markdown FROM sources WHERE citekey = $citekey"
      .query[Option[Body.Text]]
      .rows
      .map(_.headOption.flatten)

  def citekeys(using ReadTx): Either[Problems, Vector[Citekey]] =
    sql"""SELECT citekey FROM sources ORDER BY citekey COLLATE "C"""".query[Citekey].rows

  def aliases(using ReadTx): Either[Problems, Vector[Source.Alias]] =
    sql"""SELECT alias, citekey FROM source_aliases ORDER BY alias COLLATE "C""""
      .query[(Citekey, Citekey)]
      .rows
      .map(_.map((former, current) => Source.Alias(former = former, current = current)))

  def linked(names: Set[Citekey])(using ReadTx): Either[Problems, Vector[Source.Link]] =
    val wanted = names.toVector
    sql"""SELECT t.target, s.citekey, CASE WHEN s.citekey = t.target THEN 0 ELSE 2 END
          FROM unnest($wanted::text[]) AS t(target)
          JOIN sources s ON s.citekey = t.target OR s.citekey LIKE t.target || '#_%' ESCAPE '#'
          UNION ALL
          SELECT t.target, a.citekey, 1
          FROM unnest($wanted::text[]) AS t(target)
          JOIN source_aliases a ON a.alias = t.target"""
      .query[(Citekey, Citekey, Int)]
      .rows
      .map(_.map((name, citekey, rank) => Source.Link(name = name, citekey = citekey, rank = ranked(rank))))

  private def ranked(rank: Int): Source.Link.Rank = rank match
    case 0 => Source.Link.Rank.Exact
    case 1 => Source.Link.Rank.Former
    case _ => Source.Link.Rank.Prefix

  def unread(read: Source.Read, page: Paging)(using ReadTx): Either[Problems, Paging.Paged[Source]] =
    val keys = read.citekeys.toVector
    val ids = read.uids.toVector
    val unmarked = sql"NOT (citekey = ANY($keys::text[]) OR uid = ANY($ids::uuid[]))"
    for
      found <-
        sql"${SourceRow.selected} WHERE $unmarked ORDER BY lower(title), citekey LIMIT ${page.size} OFFSET ${page.from}"
          .query[SourceRow]
          .rows
          .flatMap(found => SourceRow.decoded(found.map(_.source)))
      total <- sql"SELECT count(*)::int FROM sources WHERE $unmarked".query[Paging.Total].rows
    yield Paging.Paged(found, total.headOption.getOrElse(Paging.Total(0)))

  def known(citekeys: Set[Citekey], uids: Set[Id[Record]])(using ReadTx): Either[Problems, Source.Known] =
    val keys = citekeys.toVector
    val ids = uids.toVector
    for
      renamed <- sql"""SELECT DISTINCT ON (alias) alias, citekey FROM source_aliases WHERE alias = ANY($keys::text[])
                        ORDER BY alias, created_at DESC, citekey"""
        .query[(Citekey, Citekey)]
        .rows
      wanted = (citekeys ++ renamed.map((_, current) => current)).toVector
      found <- sql"""${SourceRow.selected} WHERE citekey = ANY($wanted::text[]) OR uid = ANY($ids::uuid[])
                     ORDER BY citekey COLLATE "C""""
        .query[SourceRow]
        .rows
        .flatMap(found => SourceRow.decoded(found.map(_.source)))
    yield Source.Known(sources = found, renamed = renamed.toMap)

  def outgoing(citekey: Citekey)(using ReadTx): Either[Problems, Set[Edge.Kind]] =
    sql"""SELECT kind FROM edges WHERE src = $citekey
          UNION SELECT kind FROM unresolved_edges WHERE src = $citekey"""
      .query[KindWord]
      .rows
      .map(_.flatMap(_.kind).toSet)

  def insert(source: Source)(using WriteTx): Either[Problems, Source] =
    one(
      source,
      sql"""INSERT INTO sources (citekey, uid, title, authors, doi, year, venue, status, topics, regions, tags, period,
                                 cited_by_count, influential_citations, summary, notes, source, calibre_id,
                                 added_date, updated_at, creator, origin)
            VALUES (${source.citekey}, ${source.uid}, ${source.title}, ${source.authors}, ${source.doi},
                    ${source.year}, ${source.venue}, ${SourceRow.word(source.status)}, ${source.topics},
                    ${source.regions}, ${source.tags}, ${source.period}, ${source.citedBy}, ${source.influential},
                    ${source.summary}, ${source.notes}, ${source.provenance}, ${source.calibre}, ${source.added},
                    ${source.updated}, ${StoredCreator.written(
          source.creator
        )}::jsonb, ${source.origin})""".update.written
    )

  def rewrite(source: Source, stored: Source.Time)(using WriteTx): Either[Problems, Source] =
    one(
      source,
      sql"""UPDATE sources SET title = ${source.title}, authors = ${source.authors}, doi = ${source.doi},
                   year = ${source.year}, venue = ${source.venue}, status = ${SourceRow.word(source.status)},
                   topics = ${source.topics}, regions = ${source.regions}, tags = ${source.tags},
                   period = ${source.period}, cited_by_count = ${source.citedBy},
                   influential_citations = ${source.influential}, summary = ${source.summary},
                   notes = ${source.notes}, source = ${source.provenance}, calibre_id = ${source.calibre},
                   updated_at = ${source.updated}
             WHERE citekey = ${source.citekey} AND updated_at = $stored""".update.written
    ).left.map(_ => NonEmptyVector.one(Patch.Problem.Stale(source.citekey, stored)))

  def rescan(citekey: Citekey, scan: Option[Body.Text], body: Body)(using WriteTx): Either[Problems, Unit] =
    val scanned = sql"UPDATE sources SET ocr_markdown = $scan WHERE citekey = $citekey".update.written
    val _ = sql"DELETE FROM source_chunks WHERE citekey = $citekey".update.written
    val _ = body.chunks.map(chunk => sql"""INSERT INTO source_chunks (citekey, ord, heading, body)
            VALUES ($citekey, ${chunk.ord}, ${chunk.heading}, ${chunk.text})""".update.written)
    if scanned == 1 then Right(()) else Left(NonEmptyVector.one(Source.Problem.Missing(citekey)))

  def findings(citekey: Citekey)(using ReadTx): Either[Problems, Vector[Finding]] =
    sql"""${FindingRow.selected} WHERE citekey = $citekey ORDER BY id COLLATE "C""""
      .query[FindingRow]
      .rows
      .flatMap(found => FindingRow.decoded(found.map(_.finding)))

  def refind(citekey: Citekey, findings: Vector[Finding])(using WriteTx): Either[Problems, Unit] =
    val kept = findings.map(_.id)
    val _ = sql"DELETE FROM findings WHERE citekey = $citekey AND NOT (id = ANY($kept::text[]))".update.written
    val _ = findings.map { finding =>
      val latitude = finding.point.map(_.latitude)
      val longitude = finding.point.map(_.longitude)
      sql"""INSERT INTO findings (id, uid, citekey, claim, region_name, geom, period, period_name, tags, confidence,
                                  significance, creator, created_at, updated_at, origin)
            VALUES (${finding.id}, ${finding.uid}, ${finding.citekey}, ${finding.claim}, ${finding.region},
                    ST_SetSRID(ST_MakePoint($longitude::float8, $latitude::float8), 4326), ${finding.period},
                    ${finding.periodName}, ${finding.tags}, ${finding.confidence.map(FindingRow.word)},
                    ${finding.significance.map(FindingRow.word)}, ${StoredCreator.written(finding.creator)}::jsonb,
                    ${finding.created}, ${finding.updated}, ${finding.origin})
            ON CONFLICT (id) DO UPDATE SET citekey = EXCLUDED.citekey, claim = EXCLUDED.claim,
              region_name = EXCLUDED.region_name, geom = EXCLUDED.geom, period = EXCLUDED.period,
              period_name = EXCLUDED.period_name, tags = EXCLUDED.tags, confidence = EXCLUDED.confidence,
              significance = EXCLUDED.significance, updated_at = EXCLUDED.updated_at""".update.written
    }
    Right(())

  private def one(source: Source, count: Int): Either[Problems, Source] =
    if count == 1 then Right(source) else Left(NonEmptyVector.one(Source.Problem.Missing(source.citekey)))

  def renamed(former: Citekey)(using ReadTx): Either[Problems, Option[Citekey]] =
    sql"SELECT citekey FROM source_aliases WHERE alias = $former ORDER BY created_at DESC, citekey LIMIT 1"
      .query[Citekey]
      .rows
      .map(_.headOption)

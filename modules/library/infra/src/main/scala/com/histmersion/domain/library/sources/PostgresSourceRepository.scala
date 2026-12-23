package com.histmersion
package domain.library.sources

import domain.catalogue.gazetteer.GazetteerService
import domain.catalogue.places.FindingPlaces
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.paging.Paging
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.citations.Edge
import domain.library.citations.stored.{EdgeRow, KindWord}
import domain.library.findings.Finding
import domain.library.findings.stored.FindingRow
import domain.library.sources.stored.SourceRow
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.PeriodDb.given
import kernel.boundary.db.TextArrayDb.given
import kernel.boundary.db.UuidArrayDb.given
import util.data.diagnostics.Figure
import util.data.maintenance.Maintenance
import util.database.Schema
import util.database.Sql.rows
import util.database.Sql.written
import util.database.stored.StoredCreator
import util.identity.Record
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql

final class PostgresSourceRepository(
    placement: Option[(FindingPlaces.Repository, GazetteerService.ToleranceKm)] = None
) extends Source.Repository:
  def guarded(using ReadTx): Either[Problems, Maintenance.Rows] =
    sql"SELECT count(*) FROM sources".query[Maintenance.Rows].rows.map(_.headOption.getOrElse(Maintenance.Rows(0L)))

  def figures(using ReadTx): Either[Problems, Source.Figures] =
    sql"SELECT (SELECT count(*) FROM sources), (SELECT count(*) FROM findings)"
      .query[(Figure.Count, Figure.Count)]
      .rows
      .map(
        _.headOption.fold(Source.Figures(sources = Figure.Count(0L), findings = Figure.Count(0L)))(
          (sources, findings) => Source.Figures(sources = sources, findings = findings)
        )
      )

  def bodySizes(after: Option[Maintenance.After])(using ReadTx): Either[Problems, Vector[Source.Sized]] =
    sql"""SELECT citekey, coalesce(length(ocr_markdown), 0) FROM sources
          WHERE $after::text IS NULL OR citekey COLLATE "C" > $after::text COLLATE "C"
          ORDER BY citekey COLLATE "C""""
      .query[(Citekey, Body.Chars)]
      .rows
      .map(_.map((key, chars) => Source.Sized(key, chars)))

  def isbn(uid: Id[Record])(using ReadTx): Either[Problems, Option[Source.Isbn]] =
    sql"""SELECT value FROM source_identifiers WHERE source_uid = $uid AND scheme = 'isbn'
          ORDER BY value COLLATE "C" LIMIT 1""".query[Source.Isbn].rows.map(_.headOption)

  def holders(sha256: Source.Sha256)(using ReadTx): Either[Problems, Vector[Citekey]] =
    sql"""SELECT citekey FROM sources WHERE sha256 = $sha256 ORDER BY citekey COLLATE "C"""".query[Citekey].rows

  def holdingDois(dois: Vector[Source.Doi])(using ReadTx): Either[Problems, Vector[(Source.Doi, Citekey)]] =
    sql"""SELECT lower(btrim(doi)), citekey FROM sources WHERE lower(btrim(doi)) = ANY($dois::text[])
          ORDER BY lower(btrim(doi)) COLLATE "C", citekey COLLATE "C""""
      .query[(Source.Doi, Citekey)]
      .rows

  def find(citekey: Citekey)(using ReadTx): Either[Problems, Option[Source]] =
    sql"${SourceRow.selected} WHERE citekey = $citekey"
      .query[SourceRow.Columns]
      .rows
      .map(_.map(SourceRow.fromTuple))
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

  def noting(slug: ArticleMentions.Slug)(using ReadTx): Either[Problems, Vector[ArticleMentions.Noting]] =
    sql"""SELECT citekey, title FROM sources
           WHERE strpos(coalesce(notes, ''), '[[' || $slug || ']]') > 0
              OR strpos(coalesce(notes, ''), '[[' || $slug || '|') > 0
           ORDER BY citekey COLLATE "C""""
      .query[(Citekey, Source.Title)]
      .rows
      .map(_.map((citekey, title) => ArticleMentions.Noting(citekey, title)))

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
          .query[SourceRow.Columns]
          .rows
          .map(_.map(SourceRow.fromTuple))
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
        .query[SourceRow.Columns]
        .rows
        .map(_.map(SourceRow.fromTuple))
        .flatMap(found => SourceRow.decoded(found.map(_.source)))
    yield Source.Known(sources = found, renamed = renamed.toMap)

  def formers(citekey: Citekey)(using ReadTx): Either[Problems, Set[Citekey]] =
    sql"SELECT alias FROM source_aliases WHERE citekey = $citekey".query[Citekey].rows.map(_.toSet)

  def wired(citekey: Citekey)(using ReadTx): Either[Problems, Edge.Wired] =
    for
      resolved <- sql"""SELECT src, dst, kind, creator::text, created_at FROM edges WHERE src = $citekey
                        ORDER BY kind, dst COLLATE "C""""
        .query[EdgeRow.Columns]
        .rows
        .map(_.map(EdgeRow.fromTuple))
        .flatMap(found => EdgeRow.decoded(Schema.Table("edges"), found.map(_.edge)))
      parked <- sql"""SELECT src, dst, kind, creator::text, NULL::timestamptz FROM unresolved_edges WHERE src = $citekey
                      ORDER BY kind, dst COLLATE "C""""
        .query[EdgeRow.Columns]
        .rows
        .map(_.map(EdgeRow.fromTuple))
        .flatMap(found => EdgeRow.decoded(Schema.Table("unresolved_edges"), found.map(_.parked)))
    yield Edge.Wired(resolved = resolved, parked = parked)

  def rewire(citekey: Citekey, wired: Edge.Wired, stamp: Source.Time)(using WriteTx): Either[Problems, Unit] =
    val resolvedTargets = wired.resolved.map(_.to)
    val resolvedKinds = wired.resolved.map(edge => KindWord.of(edge.kind))
    val parkedTargets = wired.parked.map(_.to)
    val parkedKinds = wired.parked.map(edge => KindWord.of(edge.kind))
    val _ = sql"""DELETE FROM edges e WHERE e.src = $citekey AND NOT EXISTS (
                    SELECT 1 FROM unnest($resolvedTargets::text[], $resolvedKinds::text[]) AS w(dst, kind)
                     WHERE w.dst = e.dst AND w.kind = e.kind)""".update.written
    val _ = sql"""DELETE FROM unresolved_edges e WHERE e.src = $citekey AND NOT EXISTS (
                    SELECT 1 FROM unnest($parkedTargets::text[], $parkedKinds::text[]) AS w(dst, kind)
                     WHERE w.dst = e.dst AND w.kind = e.kind)""".update.written
    val _ = wired.resolved.map(edge => sql"""INSERT INTO edges (src, dst, kind, creator, created_at)
            VALUES (${edge.from}, ${edge.to}, ${KindWord.of(edge.kind)},
                    ${StoredCreator.column(edge.creator)}, ${edge.created})
            ON CONFLICT DO NOTHING""".update.written)
    val _ = wired.parked.map(edge => sql"""INSERT INTO unresolved_edges (src, dst, kind, creator)
            VALUES (${edge.from}, ${edge.to}, ${KindWord.of(edge.kind)}, ${StoredCreator.column(edge.creator)})
            ON CONFLICT DO NOTHING""".update.written)
    Right(restamp(Vector(citekey), stamp))

  def promote(citekey: Citekey, at: Source.Time)(using WriteTx): Either[Problems, Unit] =
    val created = Edge.Time.lift.carried(at)
    sql"SELECT DISTINCT src FROM unresolved_edges WHERE dst = $citekey".query[Citekey].rows.map { citing =>
      val _ = sql"""INSERT INTO edges (src, dst, kind, creator, created_at)
                    SELECT src, dst, kind, creator, $created FROM unresolved_edges WHERE dst = $citekey
                    ON CONFLICT DO NOTHING""".update.written
      val _ = sql"DELETE FROM unresolved_edges WHERE dst = $citekey".update.written
      restamp(citing, at)
    }

  private def restamp(citekeys: Vector[Citekey], at: Source.Time)(using WriteTx): Unit =
    val _ = sql"""UPDATE sources SET updated_at = $at
                  WHERE citekey = ANY($citekeys::text[]) AND updated_at IS DISTINCT FROM $at""".update.written

  def parked(using ReadTx): Either[Problems, Vector[Edge.Unresolved]] =
    sql"""SELECT src, dst, kind, creator::text, NULL::timestamptz FROM unresolved_edges
          ORDER BY src COLLATE "C", kind, dst COLLATE "C""""
      .query[EdgeRow.Columns]
      .rows
      .map(_.map(EdgeRow.fromTuple))
      .flatMap(found => EdgeRow.decoded(Schema.Table("unresolved_edges"), found.map(_.parked)))

  def resolve(moved: Vector[Edge.Moved], at: Source.Time)(using WriteTx): Either[Problems, Unit] =
    val _ = moved.map { move =>
      val edge = move.resolved
      val parked = move.parked
      val _ = sql"""INSERT INTO edges (src, dst, kind, creator, created_at)
                    VALUES (${edge.from}, ${edge.to}, ${KindWord.of(edge.kind)},
                            ${StoredCreator.column(edge.creator)}, ${edge.created})
                    ON CONFLICT DO NOTHING""".update.written
      sql"""DELETE FROM unresolved_edges
             WHERE src = ${parked.from} AND dst = ${parked.to} AND kind = ${KindWord.of(parked.kind)}""".update.written
    }
    Right(restamp(moved.map(_.resolved.from).distinct, at))

  def insert(source: Source)(using WriteTx): Either[Problems, Source] =
    one(
      source,
      sql"""INSERT INTO sources (citekey, uid, title, authors, doi, year, venue, status, topics, regions, tags, period,
                                 cited_by_count, influential_citations, summary, notes, source, calibre_id,
                                 added_date, updated_at, creator, origin, sha256)
            VALUES (${source.citekey}, ${source.uid}, ${source.title}, ${source.authors}, ${source.doi},
                    ${source.year}, ${source.venue}, ${SourceRow.word(source.status)}, ${source.topics},
                    ${source.regions}, ${source.tags}, ${source.period}, ${source.citedBy}, ${source.influential},
                    ${source.summary}, ${source.notes}, ${source.provenance}, ${source.calibre}, ${source.added},
                    ${source.updated}, ${StoredCreator.column(
          source.creator
        )}, ${source.origin}, ${source.sha256})""".update.written
    )

  def carried(source: Source, expected: Option[Source.Time], isbns: Vector[Source.Isbn])(using
      WriteTx
  ): Either[Problems, Unit] =
    val written = expected match
      case None     => insert(source)
      case Some(at) => rewrite(source, at)
    written.map { _ =>
      val _ =
        sql"UPDATE sources SET origin = ${source.origin}, added_date = ${source.added} WHERE uid = ${source.uid}".update.written
      val _ = sql"DELETE FROM source_identifiers WHERE source_uid = ${source.uid} AND scheme = 'isbn'".update.written
      isbns.distinct.sorted.foreach { value =>
        val _ =
          sql"INSERT INTO source_identifiers (source_uid, scheme, value) VALUES (${source.uid}, 'isbn', $value)".update.written
      }
    }

  def carriedFinding(finding: Finding)(using WriteTx): Either[Problems, Unit] =
    val latitude = finding.point.map(_.latitude)
    val longitude = finding.point.map(_.longitude)
    val _ = sql"""INSERT INTO findings (uid, origin, id, citekey, claim, region_name, geom, period, period_name,
                        tags, confidence, significance, creator, created_at, updated_at)
                  VALUES (${finding.uid}, ${finding.origin}, ${finding.id}, ${finding.citekey}, ${finding.claim},
                        ${finding.region}, ST_SetSRID(ST_MakePoint($longitude::float8, $latitude::float8), 4326),
                        ${finding.period}, ${finding.periodName}, ${finding.tags},
                        ${finding.confidence.map(FindingRow.word)}, ${finding.significance.map(FindingRow.word)},
                        ${StoredCreator.column(finding.creator)}, ${finding.created}, ${finding.updated})
                  ON CONFLICT (uid) DO UPDATE SET origin = EXCLUDED.origin, id = EXCLUDED.id,
                        citekey = EXCLUDED.citekey, claim = EXCLUDED.claim, region_name = EXCLUDED.region_name,
                        geom = EXCLUDED.geom, period = EXCLUDED.period, period_name = EXCLUDED.period_name,
                        tags = EXCLUDED.tags, confidence = EXCLUDED.confidence,
                        significance = EXCLUDED.significance, updated_at = EXCLUDED.updated_at""".update.written
    Right(())

  def removeFinding(uid: Id[Record])(using WriteTx): Either[Problems, Unit] =
    val _ = sql"DELETE FROM findings WHERE uid = $uid".update.written
    Right(())

  def rewrite(source: Source, stored: Source.Time)(using WriteTx): Either[Problems, Source] =
    one(
      source,
      sql"""UPDATE sources SET title = ${source.title}, authors = ${source.authors}, doi = ${source.doi},
                   year = ${source.year}, venue = ${source.venue}, status = ${SourceRow.word(source.status)},
                   topics = ${source.topics}, regions = ${source.regions}, tags = ${source.tags},
                   period = ${source.period}, cited_by_count = ${source.citedBy},
                   influential_citations = ${source.influential}, summary = ${source.summary},
                   notes = ${source.notes}, source = ${source.provenance}, calibre_id = ${source.calibre},
                   sha256 = ${source.sha256}, updated_at = ${source.updated}
             WHERE citekey = ${source.citekey} AND updated_at = $stored""".update.written
    ).left
      .map(_ => NonEmptyVector.one(Patch.Problem.Stale(source.citekey, stored)))
      .flatMap(written => placed(written.citekey).map(_ => written))

  def license(citekey: Citekey, licence: Source.Licence, at: Source.Time, stored: Source.Time)(using
      WriteTx
  ): Either[Problems, Unit] =
    val changed =
      sql"""UPDATE sources SET license = $licence, updated_at = $at
             WHERE citekey = $citekey AND updated_at = $stored""".update.written
    if changed == 1 then Right(()) else Left(NonEmptyVector.one(Patch.Problem.Stale(citekey, stored)))

  def rescan(citekey: Citekey, scan: Option[Body.Text], body: Body)(using WriteTx): Either[Problems, Unit] =
    val scanned = sql"UPDATE sources SET ocr_markdown = $scan WHERE citekey = $citekey".update.written
    val _ = sql"DELETE FROM source_chunks WHERE citekey = $citekey".update.written
    val _ = body.chunks.map(chunk => sql"""INSERT INTO source_chunks (citekey, ord, heading, body)
            VALUES ($citekey, ${chunk.ord}, ${chunk.heading}, ${chunk.text})""".update.written)
    if scanned == 1 then Right(()) else Left(NonEmptyVector.one(Source.Problem.Missing(citekey)))

  def findings(citekey: Citekey)(using ReadTx): Either[Problems, Vector[Finding]] =
    sql"""${FindingRow.selected} WHERE citekey = $citekey ORDER BY id COLLATE "C""""
      .query[FindingRow.Columns]
      .rows
      .map(_.map(FindingRow.fromTuple))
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
                    ${finding.significance.map(FindingRow.word)}, ${StoredCreator.column(finding.creator)},
                    ${finding.created}, ${finding.updated}, ${finding.origin})
            ON CONFLICT (id) DO UPDATE SET citekey = EXCLUDED.citekey, claim = EXCLUDED.claim,
              region_name = EXCLUDED.region_name, geom = EXCLUDED.geom, period = EXCLUDED.period,
              period_name = EXCLUDED.period_name, tags = EXCLUDED.tags, confidence = EXCLUDED.confidence,
              significance = EXCLUDED.significance, updated_at = EXCLUDED.updated_at""".update.written
    }
    placed(citekey)

  private def placed(citekey: Citekey)(using WriteTx): Either[Problems, Unit] =
    placement.fold[Either[Problems, Unit]](Right(())) { (places, tolerance) =>
      find(citekey).flatMap(source => places.materialiseSources(source.toVector.map(_.uid), tolerance))
    }

  def collision(citekey: Citekey)(using ReadTx): Either[Problems, Option[Finding.Id]] =
    val prefix = Finding.Id.prefix(citekey)
    sql"""SELECT id FROM findings WHERE left(id, length($prefix)) = $prefix ORDER BY id COLLATE "C" LIMIT 1"""
      .query[Finding.Id]
      .rows
      .map(_.headOption)

  def unalias(name: Citekey, current: Citekey, at: Source.Time)(using WriteTx): Either[Problems, Unit] =
    val _ = (current, at)
    val _ = sql"DELETE FROM source_aliases WHERE alias = $name".update.written
    Right(())

  def rekey(rename: Rename, at: Source.Time)(using WriteTx): Either[Problems, Rename.Count] =
    val moved = sql"""UPDATE sources SET citekey = ${rename.to}, updated_at = $at
                      WHERE citekey = ${rename.from}""".update.written
    val prefix = Finding.Id.prefix(rename.from)
    val findings = sql"""UPDATE findings SET id = ${rename.to} || substr(id, length($prefix)), updated_at = $at
                         WHERE citekey = ${rename.to} AND left(id, length($prefix)) = $prefix""".update.written
    if moved == 1 then Right(Rename.Count.of(findings))
    else Left(NonEmptyVector.one(Source.Problem.Missing(rename.from)))

  def waiting(citekey: Citekey)(using ReadTx): Either[Problems, Vector[Edge.Name]] =
    sql"""SELECT DISTINCT dst FROM unresolved_edges
          WHERE dst = $citekey OR left($citekey, length(dst) + 1) = dst || '_'
          ORDER BY dst"""
      .query[Edge.Name]
      .rows

  def promoteAs(name: Edge.Name, citekey: Citekey, at: Source.Time)(using WriteTx): Either[Problems, Rename.Count] =
    val created = Edge.Time.lift.carried(at)
    sql"SELECT DISTINCT src FROM unresolved_edges WHERE dst = $name AND src <> $citekey".query[Citekey].rows.map {
      citing =>
        val promoted = sql"""INSERT INTO edges (src, dst, kind, creator, created_at)
                             SELECT src, $citekey, kind, creator, $created FROM unresolved_edges
                             WHERE dst = $name AND src <> $citekey
                             ON CONFLICT DO NOTHING""".update.written
        val _ = sql"DELETE FROM unresolved_edges WHERE dst = $name AND src <> $citekey".update.written
        restamp(citing, at)
        Rename.Count.of(promoted)
    }

  def mentioning(needle: Rename.Needle)(using ReadTx): Either[Problems, Vector[Source.Mentioning]] =
    sql"""SELECT citekey, summary, notes FROM sources
          WHERE strpos(lower(coalesce(notes, '') || ' ' || coalesce(summary, '')), $needle) > 0
          ORDER BY citekey"""
      .query[(Citekey, Option[Source.Summary], Option[Source.Notes])]
      .rows
      .map(_.map((citekey, summary, notes) => Source.Mentioning(citekey = citekey, summary = summary, notes = notes)))

  def retext(retext: Rename.Retext, at: Source.Time)(using WriteTx): Either[Problems, Unit] =
    val _ = sql"""UPDATE sources SET summary = ${retext.summary}, notes = ${retext.notes}, updated_at = $at
                  WHERE citekey = ${retext.citekey}""".update.written
    Right(())

  def alias(rename: Rename, at: Source.Time)(using WriteTx): Either[Problems, Unit] =
    val _ = sql"""INSERT INTO source_aliases (alias, citekey, created_at) VALUES (${rename.from}, ${rename.to}, $at)
                  ON CONFLICT (alias) DO UPDATE SET citekey = EXCLUDED.citekey""".update.written
    Right(())

  def counted(citekey: Citekey)(using ReadTx): Either[Problems, Vector[Deletion.Count]] =
    val parts = Vector(
      Deletion.Part.Findings,
      Deletion.Part.FindingPlaces,
      Deletion.Part.EdgesOut,
      Deletion.Part.ParkedOut,
      Deletion.Part.EdgesIn,
      Deletion.Part.Chunks,
      Deletion.Part.Assessments,
      Deletion.Part.Aliases,
      Deletion.Part.Identifiers
    )
    sql"""SELECT 0, count(*)::int FROM findings WHERE citekey = $citekey
          UNION ALL SELECT 1, count(*)::int FROM finding_places p JOIN findings f ON f.id = p.finding_id
                     WHERE f.citekey = $citekey
          UNION ALL SELECT 2, count(*)::int FROM edges WHERE src = $citekey
          UNION ALL SELECT 3, count(*)::int FROM unresolved_edges WHERE src = $citekey
          UNION ALL SELECT 4, count(*)::int FROM edges WHERE dst = $citekey AND src <> $citekey
          UNION ALL SELECT 5, count(*)::int FROM source_chunks WHERE citekey = $citekey
          UNION ALL SELECT 6, count(*)::int FROM assessments WHERE citekey = $citekey
          UNION ALL SELECT 7, count(*)::int FROM source_aliases WHERE citekey = $citekey
          UNION ALL SELECT 8, count(*)::int FROM source_identifiers i JOIN sources s ON s.uid = i.source_uid
                     WHERE s.citekey = $citekey"""
      .query[(Int, Int)]
      .rows
      .map(_.flatMap((index, rows) => parts.lift(index).map(part => Deletion.Count(part, Deletion.Rows.of(rows)))))

  def citing(citekey: Citekey)(using ReadTx): Either[Problems, Vector[Edge]] =
    sql"""SELECT src, dst, kind, creator::text, created_at FROM edges WHERE dst = $citekey AND src <> $citekey
          ORDER BY src COLLATE "C", kind"""
      .query[EdgeRow.Columns]
      .rows
      .map(_.map(EdgeRow.fromTuple))
      .flatMap(found => EdgeRow.decoded(Schema.Table("edges"), found.map(_.edge)))

  def remove(citekey: Citekey, citing: Vector[Edge], creator: Creator, at: Source.Time)(using
      WriteTx
  ): Either[Problems, Unit] =
    val _ = sql"""INSERT INTO unresolved_edges (src, dst, kind, creator)
                  SELECT src, dst, kind, ${StoredCreator.column(creator)} FROM edges
                  WHERE dst = $citekey AND src <> $citekey
                  ON CONFLICT DO NOTHING""".update.written
    val removed = sql"DELETE FROM sources WHERE citekey = $citekey".update.written
    restamp(citing.map(_.from).distinct, at)
    if removed == 1 then Right(()) else Left(NonEmptyVector.one(Source.Problem.Missing(citekey)))

  private def one(source: Source, count: Int): Either[Problems, Source] =
    if count == 1 then Right(source) else Left(NonEmptyVector.one(Source.Problem.Missing(source.citekey)))

  def renamed(former: Citekey)(using ReadTx): Either[Problems, Option[Citekey]] =
    sql"SELECT citekey FROM source_aliases WHERE alias = $former ORDER BY created_at DESC, citekey LIMIT 1"
      .query[Citekey]
      .rows
      .map(_.headOption)

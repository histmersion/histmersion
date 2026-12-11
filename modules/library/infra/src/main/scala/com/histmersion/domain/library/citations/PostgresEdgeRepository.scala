package com.histmersion.domain.library.citations

import com.augustnagro.magnum.sql
import com.histmersion.domain.kernel.database.ReadTx
import com.histmersion.domain.kernel.problem.{Problem, Problems}
import com.histmersion.domain.kernel.time.Year
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.citations.stored.{CitedRow, ContradictionRow, EdgeRow, KindWord, NeighborRow}
import com.histmersion.domain.library.sources.stored.SourceRow
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.kernel.boundary.db.TextArrayDb.given
import com.histmersion.util.database.{DatabaseProblem, Schema}
import com.histmersion.util.database.Sql.rows
import com.histmersion.util.nonempty.NonEmptyVector

final class PostgresEdgeRepository extends Edge.Repository:
  def neighbors(citekey: Citekey, kinds: Set[Edge.Kind])(using ReadTx): Either[Problems, Vector[Neighbor]] =
    val all = kinds.isEmpty
    val words = kinds.toVector.map(KindWord.of)
    sql"""SELECT direction, kind, other, target, title, status, creator, created
            FROM (SELECT 'out' AS direction, e.kind, e.dst AS other, 'source' AS target, s.title, s.status,
                         e.creator::text AS creator, e.created_at AS created
                    FROM edges e JOIN sources s ON s.citekey = e.dst
                   WHERE e.src = $citekey AND ($all OR e.kind = ANY($words::text[]))
                  UNION ALL
                  SELECT 'out', u.kind, u.dst, 'unresolved', NULL, NULL, u.creator::text, NULL
                    FROM unresolved_edges u
                   WHERE u.src = $citekey AND ($all OR u.kind = ANY($words::text[]))
                  UNION ALL
                  SELECT 'in', e.kind, e.src, 'source', s.title, s.status, e.creator::text, e.created_at
                    FROM edges e JOIN sources s ON s.citekey = e.src
                   WHERE e.dst = $citekey AND ($all OR e.kind = ANY($words::text[]))) neighbors
           ORDER BY direction, kind, other COLLATE "C""""
      .query[NeighborRow.Columns]
      .rows
      .map(_.map(NeighborRow.fromTuple))
      .flatMap(found => PostgresEdgeRepository.decoded(found.map(_.neighbor)))

  def cited(citekeys: Set[Citekey])(using ReadTx): Either[Problems, Vector[Cited]] =
    val keys = citekeys.toVector
    sql"""SELECT citekey, title, year, status FROM sources
           WHERE citekey = ANY($keys::text[]) ORDER BY citekey COLLATE "C""""
      .query[CitedRow.Columns]
      .rows
      .map(_.map(CitedRow.fromTuple))
      .flatMap(found => PostgresEdgeRepository.decoded(found.map(_.cited)))

  def touching(citekeys: Set[Citekey])(using ReadTx): Either[Problems, Vector[Cited.Graph.Link]] =
    val keys = citekeys.toVector
    sql"SELECT src, dst, kind FROM edges WHERE src = ANY($keys::text[]) OR dst = ANY($keys::text[])"
      .query[EdgeRow.Link.Columns]
      .rows
      .map(_.map(EdgeRow.Link.fromTuple))
      .flatMap(found => PostgresEdgeRepository.decoded(found.map(_.link)))

  def disagreeing(citekeys: Set[Citekey])(using ReadTx): Either[Problems, Vector[Cited.Graph.Link]] =
    val keys = citekeys.toVector
    val disagreeing = KindWord.disagreeing
    sql"""SELECT src, dst, kind FROM edges
           WHERE kind = ANY($disagreeing::text[]) AND (src = ANY($keys::text[]) OR dst = ANY($keys::text[]))
           ORDER BY src COLLATE "C", dst COLLATE "C", kind"""
      .query[EdgeRow.Link.Columns]
      .rows
      .map(_.map(EdgeRow.Link.fromTuple))
      .flatMap(found => PostgresEdgeRepository.decoded(found.map(_.link)))
      .map(_.sorted)

  def disagreements(about: Option[Citekey], since: Option[Year])(using
      ReadTx
  ): Either[Problems, Vector[Contradiction]] =
    val disagreeing = KindWord.disagreeing
    val from = since.map(year => SourceRow.Published.lift.carried(year))
    sql"""SELECT s.citekey, s.title, s.year, s.status, e.direction, e.kind,
                 o.citekey, o.title, o.year, o.status
            FROM (SELECT src AS citekey, 'out' AS direction, kind, dst AS other
                    FROM edges WHERE kind = ANY($disagreeing::text[])
                  UNION ALL
                  SELECT dst, 'in', kind, src FROM edges WHERE kind = ANY($disagreeing::text[])) e
            JOIN sources s ON s.citekey = e.citekey
            JOIN sources o ON o.citekey = e.other
           WHERE ($about::text IS NULL OR e.citekey = $about)
             AND ($from::bigint IS NULL OR o.year IS NULL OR o.year >= $from)
           ORDER BY s.citekey COLLATE "C", e.direction, e.kind, o.citekey COLLATE "C""""
      .query[ContradictionRow.Columns]
      .rows
      .map(_.map(ContradictionRow.fromTuple))
      .flatMap(found => PostgresEdgeRepository.decoded(found.map(_.contradiction)))

  def disputed(using ReadTx): Either[Problems, Vector[Contradiction]] =
    val disagreeing = KindWord.disagreeing
    sql"""SELECT s.citekey, s.title, s.year, s.status, NULL::text, NULL::text,
                 NULL::text, NULL::text, NULL::bigint, NULL::text
            FROM sources s
           WHERE s.status IN ('contested', 'superseded', 'debunked', 'retracted')
             AND NOT EXISTS (SELECT 1 FROM edges e
                              WHERE (e.src = s.citekey OR e.dst = s.citekey)
                                AND e.kind = ANY($disagreeing::text[]))
           ORDER BY s.citekey COLLATE "C""""
      .query[ContradictionRow.Columns]
      .rows
      .map(_.map(ContradictionRow.fromTuple))
      .flatMap(found => PostgresEdgeRepository.decoded(found.map(_.contradiction)))

object PostgresEdgeRepository:
  private def decoded[A](read: Vector[Either[Schema.Column, A]]): Either[Problems, Vector[A]] =
    val unreadable: Vector[Problem] = read.collect { case Left(column) =>
      DatabaseProblem.Unreadable(table = Schema.Table("edges"), column = column)
    }
    NonEmptyVector.from(unreadable.distinct).toLeft(read.collect { case Right(model) => model })

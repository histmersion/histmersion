package com.histmersion
package domain.library.sources.exchange

import domain.kernel.database.ReadTx
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.sources.{Body, Source}
import domain.library.sources.stored.SourceRow
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import util.data.exchange.Bundle
import util.database.Sql.rows
import util.identity.Record

import com.augustnagro.magnum.sql

final class PostgresSourceExchange extends SourceExchange.Repository:
  def source(uid: Id[Record])(using ReadTx): Either[Problems, Option[Source]] =
    sql"${SourceRow.selected} WHERE uid = $uid ORDER BY uid"
      .query[SourceRow.Columns]
      .rows
      .flatMap(found => SourceRow.decoded(found.map(SourceRow.fromTuple).map(_.source)))
      .map(_.headOption)

  def aliases(scope: Bundle.Scope, after: Option[Citekey], size: Bundle.PageSize)(using
      ReadTx
  ): Either[Problems, Vector[SourceExchange.Alias]] =
    sql"""SELECT a.alias, s.citekey, s.uid, a.created_at FROM source_aliases a JOIN sources s ON s.citekey = a.citekey
          WHERE (${scope.since}::timestamptz IS NULL OR a.created_at > ${scope.since})
            AND ($after::text IS NULL OR a.alias COLLATE "C" > $after::text COLLATE "C")
          ORDER BY a.alias COLLATE "C" LIMIT $size"""
      .query[(Citekey, Citekey, Id[Record], Source.Time)]
      .rows
      .map(
        _.map((former, current, uid, at) =>
          SourceExchange.Alias(Source.Alias(former = former, current = current), uid, at)
        )
      )
  def sources(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
      ReadTx
  ): Either[Problems, Vector[Source]] =
    sql"""${SourceRow.selected}
          WHERE (${scope.since}::timestamptz IS NULL OR updated_at > ${scope.since})
            AND ($after::uuid IS NULL OR uid > $after::uuid)
          ORDER BY uid LIMIT $size"""
      .query[SourceRow.Columns]
      .rows
      .flatMap(found => SourceRow.decoded(found.map(SourceRow.fromTuple).map(_.source)))

  def known(keys: Set[Citekey])(using ReadTx): Either[Problems, Map[Citekey, Source]] =
    val wanted = keys.toVector
    sql"""${SourceRow.selected} WHERE citekey = ANY($wanted::text[]) ORDER BY citekey COLLATE "C""""
      .query[SourceRow.Columns]
      .rows
      .flatMap(found => SourceRow.decoded(found.map(SourceRow.fromTuple).map(_.source)))
      .map(_.map(source => source.citekey -> source).toMap)

  def scan(citekey: Citekey)(using ReadTx): Either[Problems, Option[Body.Text]] =
    sql"SELECT ocr_markdown FROM sources WHERE citekey = $citekey ORDER BY citekey"
      .query[Option[Body.Text]]
      .rows
      .map(_.headOption.flatten)

  def scans(citekeys: Set[Citekey])(using ReadTx): Either[Problems, Map[Citekey, Body.Text]] =
    val wanted = citekeys.toVector
    sql"""SELECT citekey, ocr_markdown FROM sources
          WHERE citekey = ANY($wanted::text[]) AND ocr_markdown IS NOT NULL ORDER BY citekey"""
      .query[(Citekey, Body.Text)]
      .rows
      .map(_.toMap)

  def scanned(using ReadTx): Either[Problems, Map[Citekey, Bundle.Digest]] =
    sql"""SELECT citekey, encode(sha256(convert_to(ocr_markdown, 'UTF8')), 'hex') FROM sources
          WHERE ocr_markdown IS NOT NULL ORDER BY citekey"""
      .query[(Citekey, Bundle.Digest)]
      .rows
      .map(_.toMap)

  def isbns(uid: Id[Record])(using ReadTx): Either[Problems, Vector[Source.Isbn]] =
    sql"""SELECT value FROM source_identifiers WHERE source_uid = $uid AND scheme = 'isbn'
          ORDER BY value COLLATE "C"""".query[Source.Isbn].rows

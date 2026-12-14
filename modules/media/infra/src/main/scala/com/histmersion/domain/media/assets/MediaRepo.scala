package com.histmersion
package domain.media.assets

import domain.catalogue.places.Place
import domain.kernel.database.ReadTx
import domain.kernel.entity.Id
import domain.kernel.paging.Paging
import domain.kernel.problem.Problems
import domain.media.assets.stored.{AssetRow, DisplayedRow, PictureRow, SourceRow}
import kernel.Like
import kernel.boundary.db.PeriodDb
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.UuidArrayDb.given
import util.database.{DatabaseProblem, Schema}
import util.database.Sql.rows
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.{sql, Frag}

final private[histmersion] class MediaRepo extends ReadService.Repository:
  def figures(source: Asset.Source)(using ReadTx): Either[Problems, Vector[Asset.Description]] =
    sql"${SourceRow.selected} WHERE citekey = $source ORDER BY name COLLATE \"C\", uid"
      .query[SourceRow.Columns]
      .rows
      .flatMap(SourceRow.decoded)

  def detail(source: Asset.Source, name: Name)(using ReadTx): Either[Problems, Option[Asset.Description]] =
    sql"${SourceRow.selected} WHERE citekey = $source AND name = $name ORDER BY uid"
      .query[SourceRow.Columns]
      .rows
      .flatMap(SourceRow.decoded)
      .map(_.headOption)

  private def filtered(provider: Option[MediaItem.Facet.Key], licence: Option[MediaItem.Facet.Key]): Frag =
    sql"""($provider::text IS NULL OR ($provider::text = 'source' AND a.provider IS NULL) OR a.provider = $provider::text)
      AND ($licence::text IS NULL OR ($licence::text = 'none' AND coalesce(btrim(a.license), '') = '')
           OR a.license = $licence::text)"""

  private def selected(query: MediaItem.Query): Frag =
    val text = query.text.flatMap(Like.of(_)).map(_.pattern)
    sql"""${filtered(provider = query.provider, licence = query.licence)}
      AND (${query.place}::text IS NULL OR EXISTS (SELECT 1 FROM media_links m WHERE m.asset_uid = a.uid
           AND m.target_type = 'place' AND m.target_id = ${query.place}::text))
      AND (${query.event}::text IS NULL OR EXISTS (SELECT 1 FROM media_links m WHERE m.asset_uid = a.uid
           AND m.target_type = 'event' AND m.target_id = ${query.event}::text))
      AND ($text::text IS NULL OR a.name ILIKE $text::text OR a.credit ILIKE $text::text OR a.provider_key ILIKE $text::text)"""

  private def targets(uids: Vector[Id[Asset]])(using ReadTx): Either[Problems, Vector[DisplayedPicture]] =
    if uids.isEmpty then Right(Vector.empty)
    else
      sql"${DisplayedRow.selected} WHERE asset_uid = ANY($uids::uuid[]) ${DisplayedRow.order}"
        .query[DisplayedRow.Columns]
        .rows
        .map(_.map(DisplayedRow.fromTuple))
        .flatMap(DisplayedRow.decoded)

  def list(query: MediaItem.Query, paging: Paging)(using ReadTx): Either[Problems, Paging.Paged[MediaItem]] =
    val condition = selected(query)
    for
      totals <- sql"SELECT count(*)::int FROM assets a WHERE $condition".query[Paging.Total].rows
      total <- totals.headOption.toRight(
        NonEmptyVector.one(
          DatabaseProblem.Unreadable(
            table = Schema.Table("assets"),
            column = Schema.Column("count")
          )
        )
      )
      rows <- sql"""WITH page AS MATERIALIZED (
        SELECT a.uid FROM assets a WHERE $condition
        ORDER BY a.retrieved_at DESC NULLS LAST, a.citekey COLLATE "C" NULLS LAST, a.name COLLATE "C", a.uid
        LIMIT ${paging.size} OFFSET ${paging.from})
        SELECT ${PictureRow.selected} FROM page p JOIN assets a ON a.uid = p.uid
        ORDER BY a.retrieved_at DESC NULLS LAST, a.citekey COLLATE "C" NULLS LAST, a.name COLLATE "C", a.uid"""
        .query[PictureRow.Columns]
        .rows
      links <- targets(rows.map(_._1._1._1))
      pictures <- PictureRow.decoded(rows, links)
    yield Paging.Paged(pictures, total)

  def show(uid: Id[Asset])(using ReadTx): Either[Problems, Option[MediaItem]] =
    for
      rows <- sql"SELECT ${PictureRow.selected} FROM assets a WHERE a.uid = $uid ORDER BY a.uid"
        .query[PictureRow.Columns]
        .rows
      links <- targets(rows.map(_._1._1._1))
      pictures <- PictureRow.decoded(rows, links)
    yield pictures.headOption

  def facets(using ReadTx): Either[Problems, MediaItem.Facets] =
    for
      providers <- sql"""SELECT key, n FROM
        (SELECT coalesce(provider, 'source') AS key, count(*)::int AS n FROM assets GROUP BY 1) AS f
        ORDER BY n DESC, key COLLATE "C"
        """.query[(MediaItem.Facet.Key, Paging.Total)].rows
      licences <- sql"""SELECT key, n FROM
        (SELECT coalesce(nullif(btrim(license), ''), 'none') AS key, count(*)::int AS n FROM assets GROUP BY 1) AS f
        ORDER BY n DESC, key COLLATE "C"
        """.query[(MediaItem.Facet.Key, Paging.Total)].rows
    yield MediaItem.Facets(
      providers.map((key, count) => MediaItem.Facet(key, count)),
      licences.map((key, count) => MediaItem.Facet(key, count))
    )

  def geo(query: MediaItem.GeoQuery, limit: Paging.Size)(using ReadTx): Either[Problems, Vector[MediaItem.Geo]] =
    val kind = query.kind.map(AssetRow.word)
    for
      rows <- sql"""SELECT ${PictureRow.selected}, a.period::text,
          ST_Y(ST_PointOnSurface(a.geom)), ST_X(ST_PointOnSurface(a.geom)) FROM assets a
        WHERE a.geom IS NOT NULL AND ($kind::text IS NULL OR a.kind = $kind::text)
          AND (${query.from}::bigint IS NULL OR a.period && int8range(${query.from}, ${query.to}))
          AND ${filtered(provider = query.provider, licence = query.licence)}
        ORDER BY lower(a.period) NULLS LAST, a.uid LIMIT $limit"""
        .query[(PictureRow.Columns, Option[String], Option[Place.Lat], Option[Place.Lon])]
        .rows
      links <- targets(rows.map(_._1._1._1._1))
      result <- rows.foldLeft[Either[Problems, Vector[MediaItem.Geo]]](Right(Vector.empty)) { (before, row) =>
        for
          previous <- before
          pictures <- PictureRow.decoded(Vector(row._1), links)
          picture <- pictures.headOption.toRight(
            NonEmptyVector.one(
              DatabaseProblem.Unreadable(
                table = Schema.Table("assets"),
                column = Schema.Column("uid")
              )
            )
          )
          period <- row._2.fold[Either[Problems, Asset.Period]](Right(Asset.Period.open))(text =>
            PeriodDb
              .bounds(text)
              .flatMap((start, end) => Asset.Period.stated(start = start, end = end).toOption)
              .toRight(
                NonEmptyVector.one(
                  DatabaseProblem.Unreadable(table = Schema.Table("assets"), column = Schema.Column("period"))
                )
              )
          )
          point <- row._3
            .zip(row._4)
            .map((lat, lon) => Place.Point(lat = lat, lon = lon))
            .toRight(NonEmptyVector.one(Asset.Problem.EmptyGeometry(picture.uid)))
        yield previous :+ MediaItem.Geo(picture, point, period)
      }
    yield result

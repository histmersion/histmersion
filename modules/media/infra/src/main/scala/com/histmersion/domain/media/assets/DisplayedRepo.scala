package com.histmersion
package domain.media.assets

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.media.assets.stored.DisplayedRow
import kernel.boundary.db.NewtypeDb.given
import util.database.Sql.{rows, written}
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql

final private[histmersion] class DisplayedRepo extends DisplayedPicture.Repository:
  def links(asset: Id[Asset])(using ReadTx): Either[Problems, Vector[DisplayedPicture]] =
    sql"${DisplayedRow.selected} WHERE asset_uid = $asset ${DisplayedRow.order}"
      .query[DisplayedRow.Columns]
      .rows
      .map(_.map(DisplayedRow.fromTuple))
      .flatMap(DisplayedRow.decoded)

  def everything(using ReadTx): Either[Problems, Vector[(DisplayedPicture, Asset.Time)]] =
    sql"""SELECT asset_uid, target_type, target_id, role, property, item, rank, basis, created_at FROM media_links
          ORDER BY asset_uid, target_type COLLATE "C", target_id COLLATE "C", role COLLATE "C""""
      .query[(DisplayedRow.Columns, Asset.Time)]
      .rows
      .flatMap(found =>
        DisplayedRow
          .decoded(found.map(row => DisplayedRow.fromTuple(row._1)))
          .map(pictures => pictures.zip(found.map(_._2)))
      )

  def displayed(target: PictureTarget, role: Option[MediaRole])(using
      ReadTx
  ): Either[Problems, Vector[DisplayedPicture]] =
    val word = role.map(_.word)
    sql"""${DisplayedRow.selected} WHERE target_type = ${target.word} AND target_id = ${target.key}
        AND ($word::text IS NULL OR role = $word::text) ${DisplayedRow.order}"""
      .query[DisplayedRow.Columns]
      .rows
      .map(_.map(DisplayedRow.fromTuple))
      .flatMap(DisplayedRow.decoded)

  def write(picture: DisplayedPicture, at: Asset.Time)(using WriteTx): Either[Problems, DisplayedPicture.Change] =
    sql"""INSERT INTO media_links (asset_uid, target_type, target_id, role, property, item, rank, basis, created_at)
          VALUES (${picture.asset}, ${picture.target.word}, ${picture.target.key}, ${picture.role.word},
            ${picture.property}, ${picture.item}, ${picture.rank}, ${picture.basis}, $at)
          ON CONFLICT (asset_uid, target_type, target_id, role) DO UPDATE SET
            property = EXCLUDED.property, item = EXCLUDED.item, rank = EXCLUDED.rank,
            basis = coalesce(EXCLUDED.basis, media_links.basis) RETURNING (xmax = 0)"""
      .query[Boolean]
      .rows
      .flatMap(_.headOption.toRight(NonEmptyVector.one(Asset.Problem.Conflict(picture.asset))))
      .map(inserted => if inserted then DisplayedPicture.Change.Inserted else DisplayedPicture.Change.Updated)

  def choose(
      source: Asset.Source,
      asset: Id[Asset],
      role: MediaRole,
      property: Option[DisplayedPicture.Property],
      at: Asset.Time
  )(using WriteTx): Either[Problems, DisplayedPicture] =
    val target = PictureTarget.Source(source)
    val word = role.word
    val deleted = sql"""DELETE FROM media_links WHERE target_type = ${target.word} AND target_id = ${target.key}
          AND role = $word AND asset_uid <> $asset""".update.written
    val inserted =
      sql"""INSERT INTO media_links (asset_uid, target_type, target_id, role, property, item, rank, created_at)
          VALUES ($asset, ${target.word}, ${target.key}, $word, $property, NULL, 0, $at)
          ON CONFLICT (asset_uid, target_type, target_id, role) DO UPDATE SET property = EXCLUDED.property""".update.written
    for
      _ <- Either.cond(deleted >= 0 && inserted == 1, (), NonEmptyVector.one(Asset.Problem.Conflict(asset)))
      selected <- displayed(target, Some(role))
      picture <- selected.find(_.asset == asset).toRight(NonEmptyVector.one(Asset.Problem.Missing(asset)))
    yield picture

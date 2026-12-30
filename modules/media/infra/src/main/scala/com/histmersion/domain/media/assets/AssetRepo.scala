package com.histmersion
package domain.media.assets

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.{Id, Revision}
import domain.kernel.problem.Problems
import domain.kernel.rights.{Attribution, Licence}
import domain.media.MediaExchange
import domain.media.assets.stored.AssetRow
import kernel.boundary.db.Binary
import kernel.boundary.db.BinaryDb.given
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import util.data.exchange.Bundle
import util.database.Sql.{rows, written}
import util.database.stored.StoredCreator
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.{sql, Frag}
import hearth.kindlings.optics.syntax.*

final private[histmersion] class AssetRepo extends Asset.Repository:
  private def located(geometry: Option[Asset.Geometry]): Frag = geometry.fold(sql"NULL")(
    _.fold(
      point = point => sql"ST_SetSRID(ST_Point(${point.lon}, ${point.lat}), 4326)",
      shape = shape => sql"ST_GeomFromEWKB(${Binary.lift.carried(shape)})"
    )
  )

  def figures(source: Asset.Source)(using ReadTx): Either[Problems, Vector[Asset]] =
    sql"${AssetRow.selected} WHERE citekey = $source ORDER BY name COLLATE \"C\", uid"
      .query[AssetRow.Columns]
      .rows
      .map(_.map(AssetRow.fromTuple))
      .flatMap(AssetRow.decoded)

  def find(uid: Id[Asset])(using ReadTx): Either[Problems, Option[Asset]] =
    sql"${AssetRow.selected} WHERE uid = $uid ORDER BY uid"
      .query[AssetRow.Columns]
      .rows
      .map(_.map(AssetRow.fromTuple))
      .flatMap(AssetRow.decoded)
      .map(_.headOption)

  def named(source: Asset.Source, name: Name)(using ReadTx): Either[Problems, Option[Asset]] =
    sql"${AssetRow.selected} WHERE citekey = $source AND name = $name ORDER BY uid"
      .query[AssetRow.Columns]
      .rows
      .map(_.map(AssetRow.fromTuple))
      .flatMap(AssetRow.decoded)
      .map(_.headOption)

  private def saved(uid: Id[Asset])(using ReadTx): Either[Problems, Asset] =
    find(uid).flatMap(_.toRight(NonEmptyVector.one(Asset.Problem.Missing(uid))))

  def locked(uid: Id[Asset])(using WriteTx): Either[Problems, Asset] =
    sql"${AssetRow.selected} WHERE uid = $uid ORDER BY uid FOR UPDATE"
      .query[AssetRow.Columns]
      .rows
      .map(_.map(AssetRow.fromTuple))
      .flatMap(AssetRow.decoded)
      .flatMap(_.headOption.toRight(NonEmptyVector.one(Asset.Problem.Missing(uid))))

  def provider(provider: Asset.Provider, key: Asset.Key)(using ReadTx): Either[Problems, Option[Asset]] =
    sql"${AssetRow.selected} WHERE provider = $provider AND provider_key = $key ORDER BY uid"
      .query[AssetRow.Columns]
      .rows
      .map(_.map(AssetRow.fromTuple))
      .flatMap(AssetRow.decoded)
      .map(_.headOption)

  def known(provider: Asset.Provider, keys: Vector[Asset.Key])(using
      ReadTx
  ): Either[Problems, Map[Asset.Key, Asset.Known]] =
    if keys.isEmpty then Right(Map.empty)
    else
      sql"""SELECT provider_key, uid, (extract(epoch FROM updated_at) * 1000000)::bigint,
                   license, license_url, author, credit FROM assets
             WHERE provider = $provider AND provider_key = ANY($keys::text[]) ORDER BY uid"""
        .query[
          (
              Asset.Key,
              Id[Asset],
              Revision[Asset],
              (Option[Licence.Statement], Option[Licence.Url], Option[Attribution.Author], Option[Attribution.Credit])
          )
        ]
        .rows
        .map(_.map { (key, uid, revision, rights) =>
          key -> Asset.Known(
            uid,
            revision,
            Rights(statement = rights._1, url = rights._2, author = rights._3, credit = rights._4)
          )
        }.toMap)

  private def attempted(asset: Asset)(using WriteTx): Int =
    val (source, provider, key, page, original) = asset.origin match
      case Asset.Origin.Source(source, page, original)          => (Some(source), None, None, page, original)
      case Asset.Origin.Provider(provider, key, page, original) => (None, Some(provider), Some(key), page, original)
    val period = AssetRow.range(asset.period)
    val count = sql"""INSERT INTO assets
      (uid, citekey, provider, provider_key, source_url, original_url, name, mime, bytes, sha256,
       width, height, kind, caption, license, license_url, author, credit, period, geom,
       thumb, thumb_mime, thumb_width, thumb_height, retrieved_at, creator, created_at, updated_at, origin)
      VALUES (${asset.uid}, $source, $provider, $key, $page, $original, ${asset.figure.name}, ${asset.figure.mime},
        ${Binary.lift.carried(
        asset.figure.bytes
      )}, ${asset.figure.sha256}, ${asset.figure.width}, ${asset.figure.height},
        ${asset.kind.map(AssetRow.word)}, ${asset.caption}, ${asset.rights.statement}, ${asset.rights.url},
        ${asset.rights.author}, ${asset.rights.credit}, $period::int8range,
        ${located(asset.geometry)},
        ${asset.thumbnail.map(f => Binary.lift.carried(f.bytes))}, ${asset.thumbnail.map(_.mime)},
        ${asset.thumbnail.flatMap(_.width)}, ${asset.thumbnail.flatMap(_.height)}, ${asset.retrieved},
        ${StoredCreator.column(asset.provenance.creator)}, ${asset.provenance.created},
        ${asset.provenance.updated}, ${asset.provenance.origin}) ON CONFLICT DO NOTHING""".update.written
    count

  def insert(asset: Asset)(using WriteTx): Either[Problems, Asset] =
    Either
      .cond(attempted(asset) == 1, (), NonEmptyVector.one(Asset.Problem.Conflict(asset.uid)))
      .flatMap(_ => saved(asset.uid))

  def carried(asset: Asset, expected: Option[Revision[Asset]])(using WriteTx): Either[Problems, Unit] =
    for
      held <- find(asset.uid)
      _ <- Either.cond(held.map(_.revision) == expected, (), NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot))
      _ <- Either.cond(
        held.forall(_.origin match
          case Asset.Origin.Source(_, _, _)      => true
          case Asset.Origin.Provider(_, _, _, _) => false),
        (),
        NonEmptyVector.one(Bundle.Refused.InvalidPage)
      )
      incoming = held.fold(asset)(old => MediaExchange.carried(existing = old, incoming = asset))
      _ <- expected match
        case None           => insert(incoming).map(_ => ())
        case Some(revision) => rewrite(incoming, revision).map(_ => ())
      _ <- incoming.origin match
        case Asset.Origin.Provider(_, _, _, _)           => Left(NonEmptyVector.one(Bundle.Refused.InvalidPage))
        case Asset.Origin.Source(source, page, original) =>
          val _ =
            sql"""UPDATE assets SET citekey = $source, origin = ${incoming.provenance.origin},
                  updated_at = ${incoming.provenance.updated}, source_url = $page, original_url = $original
                  WHERE uid = ${incoming.uid}""".update.written
          Right(())
    yield ()

  def retain(asset: Asset)(using WriteTx): Either[Problems, Unit] =
    Either.cond(attempted(asset) == 0, (), NonEmptyVector.one(Asset.Problem.Conflict(asset.uid)))

  def rewrite(asset: Asset, expected: Revision[Asset])(using WriteTx): Either[Problems, Asset] =
    val period = AssetRow.range(asset.period)
    val (page, original) = asset.origin match
      case Asset.Origin.Provider(_, _, page, original) => page -> original
      case Asset.Origin.Source(_, page, original)      => page -> original
    val count = sql"""UPDATE assets SET name = ${asset.figure.name}, mime = ${asset.figure.mime},
       bytes = ${Binary.lift.carried(asset.figure.bytes)}, sha256 = ${asset.figure.sha256},
       width = ${asset.figure.width}, height = ${asset.figure.height}, kind = ${asset.kind.map(AssetRow.word)},
       caption = ${asset.caption}, license = ${asset.rights.statement}, license_url = ${asset.rights.url},
       author = ${asset.rights.author}, credit = ${asset.rights.credit}, period = $period::int8range,
       geom = ${located(asset.geometry)},
       thumb = ${asset.thumbnail.map(f => Binary.lift.carried(f.bytes))}, thumb_mime = ${asset.thumbnail.map(_.mime)},
       thumb_width = ${asset.thumbnail.flatMap(_.width)}, thumb_height = ${asset.thumbnail.flatMap(_.height)},
       retrieved_at = ${asset.retrieved},
       source_url = CASE WHEN provider IS NOT NULL THEN $page ELSE source_url END,
       original_url = CASE WHEN provider IS NOT NULL THEN $original ELSE original_url END
       WHERE uid = ${asset.uid} AND (extract(epoch FROM updated_at) * 1000000)::bigint = $expected""".update.written
    Either.cond(count == 1, (), NonEmptyVector.one(Asset.Problem.Conflict(asset.uid))).flatMap(_ => saved(asset.uid))

  def revise(asset: Asset, expected: Revision[Asset])(using WriteTx): Either[Problems, Asset] =
    val period = AssetRow.range(asset.period)
    sql"""UPDATE assets SET kind = ${asset.kind.map(AssetRow.word)}, caption = ${asset.caption},
      license = ${asset.rights.statement}, period = $period::int8range, geom = ${located(asset.geometry)}
      WHERE uid = ${asset.uid} AND (extract(epoch FROM updated_at) * 1000000)::bigint = $expected
      RETURNING (extract(epoch FROM updated_at) * 1000000)::bigint, updated_at"""
      .query[(Revision[Asset], Asset.Time)]
      .rows
      .flatMap(
        _.headOption
          .toRight(NonEmptyVector.one(Asset.Problem.Conflict(asset.uid)))
          .map((revision, updated) =>
            asset.modify(_.revision).setTo(revision).modify(_.provenance.updated).setTo(updated)
          )
      )

  def remove(asset: Asset)(using WriteTx): Either[Problems, Unit] =
    val count = sql"""DELETE FROM assets WHERE uid = ${asset.uid}
      AND (extract(epoch FROM updated_at) * 1000000)::bigint = ${asset.revision}""".update.written
    Either.cond(count == 1, (), NonEmptyVector.one(Asset.Problem.Conflict(asset.uid)))

package com.histmersion
package domain.media.links

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.media.assets.{Asset, Name}
import domain.media.links.stored.AssetLinkRow
import kernel.boundary.db.NewtypeDb.given
import util.database.{DatabaseProblem, Schema}
import util.database.Sql.{rows, written}
import util.database.stored.StoredCreator
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql

final private[histmersion] class AssetLinkRepo extends AssetLink.Repository:
  def list(query: AssetLink.Query)(using ReadTx): Either[Problems, Vector[AssetLink]] =
    sql"""SELECT ${AssetLinkRow.columns} FROM asset_links
        WHERE (${query.source}::text IS NULL OR citekey = ${query.source}::text)
          AND (${query.name}::text IS NULL OR asset_name = ${query.name}::text)
          AND (${query.kind}::text IS NULL OR target_type = ${query.kind}::text)
          AND (${query.target}::text IS NULL OR target_id = ${query.target}::text)
        ORDER BY id"""
      .query[AssetLinkRow.Columns]
      .rows
      .map(_.map(AssetLinkRow.fromTuple))
      .flatMap(AssetLinkRow.decoded)

  def figure(source: Asset.Source, name: Name)(using ReadTx): Either[Problems, Option[Id[Asset]]] =
    sql"SELECT uid FROM assets WHERE citekey = $source AND name = $name"
      .query[Id[Asset]]
      .rows
      .map(_.headOption)

  def insert(prepared: AssetLink.Prepared)(using WriteTx): Either[Problems, AssetLink] =
    val input = prepared.input
    val provenance = prepared.provenance
    sql"""INSERT INTO asset_links
        (uid, citekey, asset_name, relation, target_type, target_id, xywh, notes, creator, created_at, updated_at, origin)
        VALUES (${prepared.uid}, ${input.source}, ${input.name}, ${input.relation.word}, ${input.target.kind.word},
          ${input.target.key}, ${input.region}, ${input.notes}, ${StoredCreator.column(provenance.creator)},
          ${provenance.created}, ${provenance.updated}, ${provenance.origin})
        RETURNING ${AssetLinkRow.columns}"""
      .query[AssetLinkRow.Columns]
      .rows
      .map(_.map(AssetLinkRow.fromTuple))
      .flatMap(AssetLinkRow.decoded)
      .flatMap(
        _.headOption.toRight(
          NonEmptyVector
            .one(DatabaseProblem.Unreadable(table = Schema.Table("asset_links"), column = Schema.Column("id")))
        )
      )

  def delete(number: AssetLink.Number)(using WriteTx): Either[Problems, AssetLink.Deleted] =
    val count = sql"DELETE FROM asset_links WHERE id = $number".update.written
    Right(if count > 0 then AssetLink.Deleted.Removed else AssetLink.Deleted.Absent)

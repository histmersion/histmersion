package com.histmersion
package domain.media.links

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import domain.media.assets.Asset
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import util.database.Sql.{rows, written}

import com.augustnagro.magnum.sql

final class PostgresMediaReferences extends MediaReferences:
  def renamed(from: Asset.Source, to: Asset.Source, at: Asset.Time)(using
      WriteTx
  ): Either[Problems, MediaReferences.Renamed] =
    val findings =
      sql"""UPDATE asset_links SET target_id = $to::text || substring(target_id FROM length($from::text) + 1)
        WHERE target_type = ${AssetLink.Kind.Finding.word} AND left(target_id, length($from::text) + 1) = $from::text || '#'""".update.written
    val sources =
      sql"""UPDATE asset_links SET target_id = $to WHERE target_type = ${AssetLink.Kind.Source.word} AND target_id = $from""".update.written
    val _ =
      sql"UPDATE media_links SET target_id = $to WHERE target_type = ${AssetLink.Kind.Source.word} AND target_id = $from".update.written
    Right(
      MediaReferences.Renamed(
        findings = MediaReferences.Count.of(findings),
        sources = MediaReferences.Count.of(sources)
      )
    )

  def report(source: Asset.Source, keys: Set[Asset.Source])(using ReadTx): Either[Problems, MediaReferences.Report] =
    val names = keys.toVector
    for
      assets <- sql"SELECT count(*)::int FROM assets WHERE citekey = $source".query[MediaReferences.Count].rows
      owned <- sql"SELECT count(*)::int FROM asset_links WHERE citekey = $source".query[MediaReferences.Count].rows
      incoming <- sql"""SELECT count(*)::int FROM asset_links WHERE NOT (citekey = ANY($names::text[])) AND
          ((target_type = ${AssetLink.Kind.Source.word} AND target_id = ANY($names::text[])) OR
           (target_type = ${AssetLink.Kind.Finding.word} AND position('#' IN target_id) > 0 AND split_part(target_id, '#', 1) = ANY($names::text[])))"""
        .query[MediaReferences.Count]
        .rows
    yield MediaReferences.Report(
      assets = assets.headOption.getOrElse(MediaReferences.Count(0)),
      owned = owned.headOption.getOrElse(MediaReferences.Count(0)),
      incoming = incoming.headOption.getOrElse(MediaReferences.Count(0))
    )

  def deleting(source: Asset.Source, keys: Set[Asset.Source], at: Asset.Time)(using WriteTx): Either[Problems, Unit] =
    val names = keys.toVector
    val _ =
      sql"DELETE FROM media_links WHERE target_type = ${AssetLink.Kind.Source.word} AND target_id = ANY($names::text[])".update.written
    val _ = sql"""DELETE FROM asset_links WHERE NOT (citekey = ANY($names::text[])) AND
        ((target_type = ${AssetLink.Kind.Source.word} AND target_id = ANY($names::text[])) OR
         (target_type = ${AssetLink.Kind.Finding.word} AND position('#' IN target_id) > 0 AND split_part(target_id, '#', 1) = ANY($names::text[])))""".update.written
    Right(())

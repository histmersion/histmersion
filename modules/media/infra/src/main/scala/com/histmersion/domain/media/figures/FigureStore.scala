package com.histmersion
package domain.media.figures

import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.entity.{Id, Revision}
import domain.kernel.problem.Problems
import domain.media.assets.Asset
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import kernel.boundary.db.UuidArrayDb.given
import util.database.Sql.{rows, written}
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.{sql, Frag}
import io.scalaland.chimney.dsl.*

import java.time.Clock

object FigureStore:
  def apply(transactor: Transactor, sources: FigureService.Sources, clock: Clock): FigureService =
    FigureService(transactor, Repository(), sources, clock)

  final private class Repository extends FigureService.Repository:
    private def selected: Frag =
      sql"""SELECT uid, citekey, (extract(epoch FROM updated_at) * 1000000)::bigint FROM assets
        WHERE provider IS NULL AND (license IS NULL OR btrim(license) = '')
        ORDER BY citekey COLLATE "C", uid"""

    def blank(using ReadTx): Either[Problems, Vector[FigureService.Candidate]] =
      sql"$selected"
        .query[(Id[Asset], Asset.Source, Revision[Asset])]
        .rows
        .map(_.map(_.transformInto[FigureService.Candidate]))

    def locked(using WriteTx): Either[Problems, Vector[FigureService.Candidate]] =
      sql"$selected FOR UPDATE"
        .query[(Id[Asset], Asset.Source, Revision[Asset])]
        .rows
        .map(_.map(_.transformInto[FigureService.Candidate]))

    def fill(changes: Vector[FigureService.Fill], at: Asset.Time)(using WriteTx): Either[Problems, Unit] =
      val uids = changes.map(_.candidate.uid)
      val licences = changes.map(_.licence)
      val count = sql"""UPDATE assets a SET license = selected.license,
        updated_at = greatest(a.updated_at + interval '1 microsecond', $at)
        FROM unnest($uids::uuid[], $licences::text[]) AS selected(uid, license)
        WHERE a.uid = selected.uid AND a.provider IS NULL AND (a.license IS NULL OR btrim(a.license) = '')""".update.written
      Either.cond(count == changes.size, (), NonEmptyVector.one(FigureService.Problem.Changed))

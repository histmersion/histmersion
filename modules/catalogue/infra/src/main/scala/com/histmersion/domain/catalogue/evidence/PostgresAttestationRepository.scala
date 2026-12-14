package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.events.Event
import domain.catalogue.evidence.stored.AttestationRow
import domain.catalogue.places.Place
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.data.exchange.{Bundle, Carried}
import util.database.Schema
import util.database.Sql.{rows, written}
import util.database.stored.StoredCreator

import com.augustnagro.magnum.{sql, Frag}

import java.time.Clock

final class PostgresAttestationRepository(exchange: Option[Carried.Site] = None, creation: Option[Clock] = None)
    extends AttestationService.Repository:
  private val cols =
    sql"a.id, a.citekey, a.target_type, a.target_id, a.quote, a.prefix, a.suffix, a.char_start, a.char_end, a.chunk_ord, a.page, a.canvas, a.xywh, a.cts_urn, a.note"

  private val returningCols =
    sql"id, citekey, target_type, target_id, quote, prefix, suffix, char_start, char_end, chunk_ord, page, canvas, xywh, cts_urn, note"

  private def where(
      citekey: Option[Event.Citekey],
      targetType: Option[Attestation.TargetType],
      targetId: Option[Attestation.TargetId]
  ): Frag =
    val ck = citekey.map(Event.Citekey.rawOf(_).trim).filter(_.nonEmpty)
    val tt = targetType.map(_.wire)
    val ti = targetId.map(Attestation.TargetId.rawOf(_).trim).filter(_.nonEmpty)
    sql"""($ck::text IS NULL OR a.citekey = $ck)
        AND ($tt::text IS NULL OR a.target_type = $tt)
        AND ($ti::text IS NULL OR a.target_id = $ti)"""

  def list(
      citekey: Option[Event.Citekey],
      targetType: Option[Attestation.TargetType],
      targetId: Option[Attestation.TargetId],
      limit: AttestationService.Limit,
      offset: AttestationService.Offset
  )(using ReadTx): Either[Problems, Attestation.Page] =
    val condition = where(citekey, targetType, targetId)
    val from = AttestationService.Offset.rawOf(offset).max(0)
    val size = AttestationService.Limit.rawOf(limit).max(1)
    for
      total <- sql"SELECT count(*)::int FROM attestations a WHERE $condition"
        .query[Int]
        .rows
        .map(_.headOption.getOrElse(0))
      found <-
        sql"SELECT $cols FROM attestations a WHERE $condition ORDER BY a.id LIMIT $size OFFSET $from"
          .query[AttestationRow.Tuple]
          .rows
          .map(_.map(AttestationRow.fromTuple))
      rows <- AttestationRow.decoded(found)
    yield
      val next = Option.when(from.toLong + size < total)(from + size)
      Attestation.Page(
        total = Attestation.Page.Total.counted(total),
        attestations = rows,
        offset = Attestation.Page.Offset.counted(from),
        next = next.map(Attestation.Page.Offset.counted)
      )

  def get(id: Attestation.Id)(using ReadTx): Either[Problems, Option[Attestation]] =
    sql"SELECT $cols FROM attestations a WHERE a.id = $id"
      .query[AttestationRow.Tuple]
      .rows
      .map(_.map(AttestationRow.fromTuple))
      .flatMap(AttestationRow.decoded(_).map(_.headOption))

  def create(att: Attestation)(using WriteTx, Creator): Either[Problems, Attestation] =
    val creator = summon[Creator]
    val mark = exchange.map(_.fresh(creator))
    val createdAt = creation.map(Bundle.Time.now).orElse(mark.map(_.updated))
    for
      id <-
        sql"""INSERT INTO attestations (citekey, target_type, target_id, quote, prefix, suffix, char_start, char_end,
                chunk_ord, page, canvas, xywh, cts_urn, note, creator, uid, origin, created_at, updated_at)
              VALUES (${att.citekey}, ${att.targetType.wire}, ${att.targetId},
                ${att.quote}, ${att.prefix}, ${att.suffix}, ${att.charStart}, ${att.charEnd}, ${att.chunkOrd},
                ${att.page}, ${att.canvas}, ${att.xywh}, ${att.ctsUrn}, ${att.note}, ${StoredCreator.written(
            creator
          )}::jsonb, coalesce(${mark.map(_.uid)}::uuid, uuidv7()),
                coalesce(${mark.map(_.origin)}::uuid, histmersion_instance_id()),
                coalesce($createdAt::timestamptz, now()),
                coalesce(${mark.map(_.updated)}::timestamptz, now()))
              RETURNING $returningCols"""
          .query[AttestationRow.Tuple]
          .rows
          .map(_.map(AttestationRow.fromTuple))
      created <- AttestationRow.decoded(id).flatMap {
        case Vector(found) => Right(found)
        case _             => Left(AttestationRow.unreadable(Schema.Column("id")))
      }
    yield created

  def update(id: Attestation.Id, edit: Attestation.Patch)(using WriteTx): Either[Problems, Boolean] =
    val statements = List.newBuilder[Frag]
    edit.quote.foreach(v => statements += sql"UPDATE attestations SET quote = $v WHERE id = $id")
    edit.prefix.foreach(v => statements += sql"UPDATE attestations SET prefix = $v WHERE id = $id")
    edit.suffix.foreach(v => statements += sql"UPDATE attestations SET suffix = $v WHERE id = $id")
    edit.charStart.foreach(v => statements += sql"UPDATE attestations SET char_start = $v WHERE id = $id")
    edit.charEnd.foreach(v => statements += sql"UPDATE attestations SET char_end = $v WHERE id = $id")
    edit.chunkOrd.foreach(v => statements += sql"UPDATE attestations SET chunk_ord = $v WHERE id = $id")
    edit.page.foreach(v => statements += sql"UPDATE attestations SET page = $v WHERE id = $id")
    edit.canvas.foreach(v => statements += sql"UPDATE attestations SET canvas = $v WHERE id = $id")
    edit.xywh.foreach(v => statements += sql"UPDATE attestations SET xywh = $v WHERE id = $id")
    edit.ctsUrn.foreach(v => statements += sql"UPDATE attestations SET cts_urn = $v WHERE id = $id")
    edit.note.foreach(v => statements += sql"UPDATE attestations SET note = $v WHERE id = $id")
    val writtenRows = statements.result().map(_.update.written)
    exchange.foreach { site =>
      val at = Bundle.Time.now(site.clock)
      if writtenRows.exists(_ > 0) then
        val _ =
          sql"UPDATE attestations SET updated_at = $at WHERE id = $id AND updated_at IS DISTINCT FROM $at".update.written
    }
    Right(writtenRows.nonEmpty && writtenRows.sum > 0)

  def delete(id: Attestation.Id)(using WriteTx): Either[Problems, Boolean] =
    Right(sql"DELETE FROM attestations WHERE id = $id".update.written > 0)

  def placeAlias(alias: Place.Id)(using ReadTx): Either[Problems, Option[Place.Id]] =
    sql"""SELECT a.place_id FROM place_aliases a
          WHERE a.alias = $alias AND NOT EXISTS (SELECT 1 FROM places p WHERE p.id = a.alias)"""
      .query[Place.Id]
      .rows
      .map(_.headOption)

  def eventAlias(alias: Event.Id)(using ReadTx): Either[Problems, Option[Event.Id]] =
    sql"SELECT event_id FROM event_aliases WHERE alias = $alias"
      .query[Event.Id]
      .rows
      .map(_.headOption)

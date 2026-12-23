package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.evidence.stored.AttestationRow
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.data.exchange.{Bundle, Carried}
import util.database.Schema
import util.database.Sql.{rows, written}
import util.database.stored.StoredCreator
import util.identity.{Origin, Record}

import com.augustnagro.magnum.sql

final class PostgresAttestationExchange extends AttestationExchange.Repository:
  def imported(values: Vector[AttestationExchange.Recorded])(using WriteTx): Either[Problems, Unit] =
    values.foldLeft[Either[Problems, Unit]](Right(())) { (done, value) =>
      done.flatMap { _ =>
        val attestation = value.attestation
        val creator = StoredCreator.column(value.mark.creator)
        {
          val _ = sql"""INSERT INTO attestations (uid, origin, citekey, target_type, target_id, quote, prefix, suffix,
                    char_start, char_end, chunk_ord, page, canvas, xywh, cts_urn, note, created_at, updated_at, creator)
              VALUES (${value.mark.uid}, ${value.mark.origin}, ${attestation.citekey}, ${attestation.targetType.wire},
                ${attestation.targetId}, ${attestation.quote}, ${attestation.prefix}, ${attestation.suffix},
                ${attestation.charStart}, ${attestation.charEnd}, ${attestation.chunkOrd}, ${attestation.page},
                ${attestation.canvas}, ${attestation.xywh}, ${attestation.ctsUrn}, ${attestation.note},
                ${value.created}, ${value.mark.updated}, $creator)
              ON CONFLICT (uid) DO UPDATE SET origin = EXCLUDED.origin, citekey = EXCLUDED.citekey,
                target_type = EXCLUDED.target_type, target_id = EXCLUDED.target_id, quote = EXCLUDED.quote,
                prefix = EXCLUDED.prefix, suffix = EXCLUDED.suffix, char_start = EXCLUDED.char_start,
                char_end = EXCLUDED.char_end, chunk_ord = EXCLUDED.chunk_ord, page = EXCLUDED.page,
                canvas = EXCLUDED.canvas, xywh = EXCLUDED.xywh, cts_urn = EXCLUDED.cts_urn, note = EXCLUDED.note,
                created_at = EXCLUDED.created_at, updated_at = EXCLUDED.updated_at""".update.written; Right(())
        }
      }
    }

  def anchored(uid: Id[Record], position: AttestationExchange.Position, at: Bundle.Time)(using
      WriteTx
  ): Either[Problems, Unit] =
    val _ = sql"""UPDATE attestations SET char_start = ${position.charStart}, char_end = ${position.charEnd},
            chunk_ord = ${position.chunkOrd}, updated_at = $at WHERE uid = $uid
            AND (char_start, char_end, chunk_ord) IS DISTINCT FROM
              (${position.charStart}::integer, ${position.charEnd}::integer, ${position.chunkOrd}::integer)""".update.written
    Right(())

  def removed(uid: Id[Record])(using WriteTx): Either[Problems, Option[Id[Origin]]] =
    sql"DELETE FROM attestations WHERE uid = $uid RETURNING origin".query[Id[Origin]].rows.map(_.headOption)

  private type Row = (AttestationRow.Tuple, (Id[Record], Id[Origin], Bundle.Time, Bundle.Time), String)

  def records(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
      ReadTx
  ): Either[Problems, Vector[AttestationExchange.Recorded]] =
    sql"""SELECT id, citekey, target_type, target_id, quote, prefix, suffix, char_start, char_end, chunk_ord,
                 page, canvas, xywh, cts_urn, note, uid, origin, updated_at, created_at, creator::text
          FROM attestations WHERE (${scope.since}::timestamptz IS NULL OR updated_at > ${scope.since})
            AND ($after::uuid IS NULL OR uid > $after::uuid) ORDER BY uid LIMIT $size""".query[Row].rows.flatMap { rows =>
      rows.foldLeft[Either[Problems, Vector[AttestationExchange.Recorded]]](Right(Vector.empty)) { (done, row) =>
        for
          found <- done
          value <- AttestationRow.fromTuple(row._1).attestation
          creator <- StoredCreator.read(row._3).toRight(AttestationRow.unreadable(Schema.Column("creator")))
        yield found :+ AttestationExchange.Recorded(
          value,
          Carried.Mark(row._2._1, row._2._2, row._2._3, creator),
          row._2._4
        )
      }
    }

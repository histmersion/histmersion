package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.evidence.stored.AttestationRow
import domain.kernel.database.ReadTx
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.data.exchange.{Bundle, Carried}
import util.database.Schema
import util.database.Sql.rows
import util.database.stored.StoredCreator
import util.identity.{Origin, Record}

import com.augustnagro.magnum.sql

final class PostgresAttestationExchange extends AttestationExchange.Repository:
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

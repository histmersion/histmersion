package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.evidence.stored.AttestationRow
import domain.catalogue.events.Event
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.database.Schema
import util.database.Sql.{rows, written}

import com.augustnagro.magnum.sql

import scala.annotation.tailrec

final class PostgresAttestationSourceReferences extends Attestation.SourceReferences:
  private def mentioning(citekey: Event.Citekey)(using ReadTx): Either[Problems, Vector[Attestation]] =
    sql"""SELECT id, citekey, target_type, target_id FROM attestations
          WHERE target_type IN (${Attestation.TargetType.Finding.wire}, ${Attestation.TargetType.Edge.wire},
                                ${Attestation.TargetType.EventDating.wire})
            AND strpos(target_id, $citekey::text) > 0
          ORDER BY id"""
      .query[(Attestation.Id, Event.Citekey, Attestation.TargetType.Raw, Attestation.TargetId)]
      .rows
      .flatMap(found => parsed(found.toList, Vector.empty))

  @tailrec private def parsed(
      rest: List[(Attestation.Id, Event.Citekey, Attestation.TargetType.Raw, Attestation.TargetId)],
      done: Vector[Attestation]
  ): Either[Problems, Vector[Attestation]] =
    rest match
      case Nil                              => Right(done)
      case (id, owner, raw, target) :: more =>
        Attestation.TargetType.parse(raw) match
          case None             => Left(AttestationRow.unreadable(Schema.Column("target_type")))
          case Some(targetType) =>
            parsed(more, done :+ Attestation(id = id, citekey = owner, targetType = targetType, targetId = target))

  @tailrec private def retargeted(rest: List[Attestation.SourceReferences.Retarget])(using WriteTx): Unit =
    rest match
      case Nil          => ()
      case move :: more =>
        val _ = sql"UPDATE attestations SET target_id = ${move.to} WHERE id = ${move.id}".update.written
        retargeted(more)

  @tailrec private def removed(rest: List[Attestation.Id])(using WriteTx): Unit =
    rest match
      case Nil        => ()
      case id :: more =>
        val _ = sql"DELETE FROM attestations WHERE id = $id".update.written
        removed(more)

  def renamed(from: Event.Citekey, to: Event.Citekey)(using
      WriteTx
  ): Either[Problems, Attestation.SourceReferences.Renamed] =
    mentioning(from).map { found =>
      val moves = Attestation.SourceReferences.retargets(found, from = from, to = to)
      retargeted(moves.toList)
      Attestation.SourceReferences.renamedOf(moves)
    }

  def counted(citekey: Event.Citekey)(using ReadTx): Either[Problems, Attestation.SourceReferences.Counted] =
    for
      own <- sql"SELECT count(*)::int FROM attestations WHERE citekey = $citekey".query[Int].rows.map(_.sum)
      found <- mentioning(citekey)
    yield Attestation.SourceReferences.Counted(
      own = Attestation.SourceReferences.Rows.counted(own),
      pointing =
        Attestation.SourceReferences.Rows.counted(found.count(Attestation.SourceReferences.pointing(_, citekey)))
    )

  def deleting(citekey: Event.Citekey)(using WriteTx): Either[Problems, Unit] =
    mentioning(citekey).map(found =>
      removed(found.filter(Attestation.SourceReferences.pointing(_, citekey)).map(_.id).toList)
    )

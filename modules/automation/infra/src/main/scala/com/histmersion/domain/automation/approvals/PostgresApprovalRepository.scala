package com.histmersion
package domain.automation.approvals

import domain.automation.agents.Checkpoint
import domain.automation.subjects.{AgentRun, Approval, OpenWork, Subject}
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.database.Sql.{rows, written}
import util.database.stored.StoredCreator
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql

final class PostgresApprovalRepository extends ApprovalService.Repository:
  import PostgresApprovalRepository.*

  def insert(proposed: ApprovalService.Proposed, at: ApprovalService.At)(using
      WriteTx,
      Creator
  ): Either[Problems, ApprovalService.Record] =
    val details = proposed.details
    val subject = Option.unless(
      proposed.kind == Approval.Kind("status-change") || proposed.kind == Approval.Kind("edge")
    )(proposed.subject)
    val inserted = sql"""INSERT INTO approvals
      (job_id, seq, kind, subject, proposal, created_at, creator, citekey, status, current_status, edge_kind, target)
      VALUES (${proposed.run}, ${proposed.seq}, ${proposed.kind}, $subject, ${proposed.payload}::jsonb,
        $at, ${StoredCreator.written(summon[Creator])}::jsonb, ${details.citekey}, ${details.status},
        ${details.current}, ${details.edgeKind}, ${details.target})
      ON CONFLICT DO NOTHING RETURNING id""".query[Approval.Id].rows
    inserted.flatMap { ids =>
      ids.headOption match
        case Some(id)                      => found(id)
        case None if proposed.seq.nonEmpty =>
          sql"SELECT id FROM approvals WHERE job_id = ${proposed.run} AND seq = ${proposed.seq} ORDER BY id"
            .query[Approval.Id]
            .rows
            .flatMap(_.headOption.toRight(NonEmptyVector.one(ApprovalService.Refused.MissingRun)))
            .flatMap(found)
        case None =>
          sql"""SELECT id FROM approvals WHERE state = ${DecisionState.Open.wire} AND kind = ${proposed.kind}
            AND citekey = ${details.citekey} AND COALESCE(status, '') = COALESCE(${details.status}, '')
            AND COALESCE(edge_kind, '') = COALESCE(${details.edgeKind}, '')
            AND COALESCE(target, '') = COALESCE(${details.target}, '') ORDER BY id"""
            .query[Approval.Id]
            .rows
            .flatMap(_.headOption.toRight(NonEmptyVector.one(ApprovalService.Refused.MissingRun)))
            .flatMap(found)
    }

  def found(id: Approval.Id)(using ReadTx): Either[Problems, ApprovalService.Record] =
    sql"$select WHERE id = $id ORDER BY id".query[Row].rows.flatMap(one(id, _))

  def locked(id: Approval.Id)(using WriteTx): Either[Problems, ApprovalService.Record] =
    sql"$select WHERE id = $id ORDER BY id FOR UPDATE".query[Row].rows.flatMap(one(id, _))

  def tally(using ReadTx): Either[Problems, ApprovalService.Tally] =
    sql"""SELECT (count(*) FILTER (WHERE state = ${DecisionState.Open.wire}))::int,
                 max(greatest(created_at, decided_at)) FROM approvals"""
      .query[(ApprovalService.Tally.Open, Option[ApprovalService.At])]
      .rows
      .map(
        _.headOption.fold(ApprovalService.Tally.of(Vector.empty))((open, latest) => ApprovalService.Tally(open, latest))
      )

  def snapshot(using ReadTx): Either[Problems, Vector[ApprovalService.Record]] =
    sql"$select ORDER BY created_at DESC, id DESC".query[Row].rows.flatMap { found =>
      found.foldLeft[Either[Problems, Vector[ApprovalService.Record]]](Right(Vector.empty))((before, row) =>
        for
          done <- before
          record <- decoded(row)
        yield done :+ record
      )
    }

  def outlines(using ReadTx): Either[Problems, Vector[ApprovalService.Outline]] =
    sql"$outlined ORDER BY created_at DESC, id DESC".query[Outlined].rows.flatMap { found =>
      found.foldLeft[Either[Problems, Vector[ApprovalService.Outline]]](Right(Vector.empty))((before, row) =>
        for
          done <- before
          outline <- outlineOf(row)
        yield done :+ outline
      )
    }

  def chosen(ids: Set[Approval.Id])(using ReadTx): Either[Problems, Vector[ApprovalService.Record]] =
    ids.toVector
      .foldLeft[Either[Problems, Vector[ApprovalService.Record]]](Right(Vector.empty))((before, id) =>
        for
          done <- before
          rows <- sql"$select WHERE id = $id ORDER BY id".query[Row].rows
          records <- rows.foldLeft[Either[Problems, Vector[ApprovalService.Record]]](Right(done))((kept, row) =>
            kept.flatMap(records => decoded(row).map(records :+ _))
          )
        yield records
      )
      .map(ApprovalService.ordered)

  def pending(since: ApprovalService.At)(using ReadTx): Either[Problems, Vector[ApprovalService.Record]] =
    sql"""$select WHERE state = ${DecisionState.Open.wire} OR decided_at >= $since
          ORDER BY created_at DESC, id DESC""".query[Row].rows.flatMap { found =>
      found.foldLeft[Either[Problems, Vector[ApprovalService.Record]]](Right(Vector.empty))((before, row) =>
        for
          done <- before
          record <- decoded(row)
        yield done :+ record
      )
    }

  def forRun(run: AgentRun.Id)(using ReadTx): Either[Problems, Vector[ApprovalService.Record]] =
    sql"$select WHERE job_id = $run ORDER BY created_at, id".query[Row].rows.flatMap { rows =>
      rows.foldLeft[Either[Problems, Vector[ApprovalService.Record]]](Right(Vector.empty))((before, row) =>
        for
          done <- before
          record <- decoded(row)
        yield done :+ record
      )
    }

  def forStep(run: AgentRun.Id, seq: Checkpoint.Seq)(using ReadTx): Either[Problems, Option[ApprovalService.Record]] =
    sql"$select WHERE job_id = $run AND seq = $seq ORDER BY id".query[Row].rows.flatMap { rows =>
      rows.headOption.fold[Either[Problems, Option[ApprovalService.Record]]](Right(None))(decoded(_).map(Some(_)))
    }

  def settle(
      record: ApprovalService.Record,
      to: DecisionState,
      at: ApprovalService.At,
      note: Option[ApprovalService.Note],
      result: ApprovalService.Result
  )(using WriteTx): Either[Problems, ApprovalService.Record] =
    if !DecisionState.allows(from = record.state, to = to) then
      Left(NonEmptyVector.one(ApprovalService.Refused.Decided(record.id)))
    else
      val changed = sql"""UPDATE approvals SET state = ${to.wire}, decided_at = $at, note = $note, result = $result
        WHERE id = ${record.id} AND state = ${record.state.wire}""".update.written
      if changed != 1 then Left(NonEmptyVector.one(ApprovalService.Refused.Decided(record.id)))
      else found(record.id)

object PostgresApprovalRepository:
  private[approvals] def select =
    sql"""SELECT id, job_id, seq, kind, COALESCE(subject, citekey), proposal::text, state, creator::text,
    created_at, decided_at, note, result, citekey, status, current_status, edge_kind, target FROM approvals"""

  private[approvals] type Row = (
      (Approval.Id, Option[AgentRun.Id], Option[Checkpoint.Seq], Approval.Kind),
      (Option[Subject], ApprovalService.Payload, Approval.State, String),
      (ApprovalService.At, Option[ApprovalService.At], Option[ApprovalService.Note], Option[ApprovalService.Result]),
      ((Option[Subject], Option[OpenWork.Text], Option[OpenWork.Text]), (Option[OpenWork.Text], Option[Subject]))
  )

  private def outlined =
    sql"""SELECT id, job_id, seq, kind, COALESCE(subject, citekey), state, creator::text,
    created_at, decided_at, note, result, citekey, status, current_status, edge_kind, target FROM approvals"""

  private type Outlined = (
      (Approval.Id, Option[AgentRun.Id], Option[Checkpoint.Seq], Approval.Kind),
      (Option[Subject], Approval.State, String),
      (ApprovalService.At, Option[ApprovalService.At], Option[ApprovalService.Note], Option[ApprovalService.Result]),
      ((Option[Subject], Option[OpenWork.Text], Option[OpenWork.Text]), (Option[OpenWork.Text], Option[Subject]))
  )

  private def outlineOf(row: Outlined): Either[Problems, ApprovalService.Outline] =
    val (
      (id, run, seq, kind),
      (subject, wire, creator),
      (created, decided, note, result),
      ((citekey, status, current), (edgeKind, target))
    ) = row
    (for
      state <- DecisionState.parsed(wire)
      by <- StoredCreator.read(creator)
      about <- subject
    yield ApprovalService.Outline(
      id = id,
      kind = kind,
      subject = about,
      run = run,
      seq = seq,
      details = ApprovalService
        .Details(citekey = citekey, status = status, current = current, edgeKind = edgeKind, target = target),
      state = state,
      creator = by,
      created = created,
      decided = decided,
      note = note,
      result = result
    )).toRight(NonEmptyVector.one(ApprovalService.Refused.Unreadable(id)))

  private def one(id: Approval.Id, rows: Vector[Row]): Either[Problems, ApprovalService.Record] =
    rows.headOption.toRight(NonEmptyVector.one(ApprovalService.Refused.Missing(id))).flatMap(decoded)

  private[approvals] def decoded(row: Row): Either[Problems, ApprovalService.Record] =
    val (
      (id, run, seq, kind),
      (subject, payload, wire, creator),
      (created, decided, note, result),
      ((citekey, status, current), (edgeKind, target))
    ) = row
    (for
      state <- DecisionState.parsed(wire)
      by <- StoredCreator.read(creator)
      about <- subject
    yield ApprovalService.Record(
      id,
      ApprovalService.Proposed(
        kind,
        about,
        run,
        seq,
        payload,
        ApprovalService
          .Details(citekey = citekey, status = status, current = current, edgeKind = edgeKind, target = target)
      ),
      state,
      by,
      created,
      decided,
      note,
      result
    )).toRight(NonEmptyVector.one(ApprovalService.Refused.Unreadable(id)))

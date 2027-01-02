package com.histmersion
package server

import domain.automation.agents.{Checkpoint, Lease, RunService, RunState, StepAttempt, StepState}
import domain.automation.approvals.{ApprovalRunFacts, ApprovalService, ApprovalSettlement, StoredProposals}
import domain.automation.models.{ModelRef, Price, Usage}
import domain.automation.subjects.{Approval, Subject}
import domain.kernel.creator.Creator
import domain.kernel.database.Transactor
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.database.Sql.written
import util.jobs.RunJobs

import com.augustnagro.magnum.{sql, Frag}

import java.time.Clock
import java.util.UUID

trait MasterWaitingRuns:
  def left(storage: RunStorage, approvals: ApprovalService, lease: Lease, run: MasterWaitingRuns.Run)(using
      Creator
  ): Either[Problems, RunService.Record]

object MasterWaitingRuns:
  final case class Recorded(checkpoint: Checkpoint, kind: StepAttempt.Kind, model: Option[ModelRef.Wire])

  enum Stop derives CanEqual:
    case Open
    case Decided(decision: ApprovalService.Decision, note: ApprovalService.Note)
    case Woken(decision: ApprovalService.Decision, note: ApprovalService.Note)

    def decided(onNext: ApprovalService.Decision): ApprovalService.Decision = this match
      case Open                 => onNext
      case Decided(decision, _) => decision
      case Woken(decision, _)   => decision

  final case class Opened(
      seq: Checkpoint.Seq,
      kind: Approval.Kind,
      subject: Subject,
      payload: ApprovalService.Payload
  )

  final case class Run(
      request: RunService.Request,
      steps: Vector[MasterWaitingRuns.Recorded],
      opened: Opened,
      stop: Stop
  )

  final class Services(clock: Clock) extends MasterWaitingRuns:
    def left(storage: RunStorage, approvals: ApprovalService, lease: Lease, run: Run)(using
        Creator
    ): Either[Problems, RunService.Record] =
      for
        queued <- storage.runs.start(lease, run.request)
        id = queued.row.id
        _ <- storage.runs.transition(lease, id, expected = RunState.Queued, to = RunState.Running)
        _ <- run.steps.foldLeft[Either[Problems, Unit]](Right(()))((before, step) =>
          before.flatMap(_ => storage.journal.record(lease, attempt(id, step)).map(_ => ()))
        )
        opened <- approvals.open(
          ApprovalService.Proposed(
            run.opened.kind,
            run.opened.subject,
            Some(ApprovalRunFacts.id(queued)),
            Some(run.opened.seq),
            run.opened.payload
          )
        )
        _ <- storage.runs.transition(lease, id, expected = RunState.Running, to = RunState.Waiting)
        _ <- run.stop match
          case Stop.Open                    => Right(())
          case Stop.Decided(decision, note) => decided(approvals, opened.id, decision, note)
          case Stop.Woken(decision, note)   =>
            decided(approvals, opened.id, decision, note).flatMap(_ =>
              storage.runs.transition(lease, id, expected = RunState.Waiting, to = RunState.Queued).map(_ => ())
            )
        found <- storage.runs.found(id)
      yield found

    private def decided(
        approvals: ApprovalService,
        id: Approval.Id,
        decision: ApprovalService.Decision,
        note: ApprovalService.Note
    )(using Creator): Either[Problems, Unit] =
      approvals
        .decide(id, decision, Some(note))(ApprovalSettlement(StoredProposals(), Vector.empty, ResearchAnswers()))(using
          Granted.ResearchWrite(Principal.Local),
          summon[Creator]
        )
        .map(_ => ())

    private def attempt(run: Id[RunJobs.Row], step: MasterWaitingRuns.Recorded): StepAttempt =
      StepAttempt(
        run = run,
        checkpoint = step.checkpoint,
        attempt = StepState.Attempt(1),
        kind = step.kind,
        model = step.model,
        actualModel = step.model,
        usage = Usage.none,
        cost = Price.Usd.none,
        error = None,
        started = RunJobs.Stamp.now(clock),
        finished = RunJobs.Stamp.now(clock),
        wouldWrite = None,
        firstCallTokens = None,
        turns = None,
        trace = Vector.empty
      )

  final class Postgres(transactor: Transactor) extends MasterWaitingRuns:
    private val seeded = Id.of[RunJobs.Row](UUID.fromString("01a2676c-3cb0-7164-9e38-58dcdd3e2a01"))
    private val id = sql"$seeded::text"

    def left(storage: RunStorage, approvals: ApprovalService, lease: Lease, run: Run)(using
        Creator
    ): Either[Problems, RunService.Record] =
      transactor
        .write(Right(statements(run).map(_.update.written)))
        .flatMap(_ => storage.runs.found(seeded))

    private def statements(run: Run): Vector[Frag] =
      val request = run.request
      val specification = request.specification
      val opened = run.opened
      Vector(
        sql"""INSERT INTO jobs (id, kind, citekey, status, pipeline, pipeline_version, target_kind, target_id,
                                model, budget_usd, budget_tokens, params, acquire_item, goal_slug, parent_job, origin,
                                dry_run, manager_id, manager_item, creator)
              VALUES ($id, 'agent', NULL, 'queued', ${request.pipeline}, ${specification.version},
                      ${specification.targetKind}, ${request.target}, NULL, NULL, NULL, ${request.params}::jsonb, NULL,
                      ${specification.goal}, NULL, ${specification.origin}, false, NULL, NULL,
                      '{"kind": "automated", "plugin": "engine", "workflow": "managers", "agent": {"kind": "code"}, "surface": "internal"}'::jsonb)""",
        sql"""UPDATE jobs SET status = 'running', heartbeat_at = now(), updated_at = now() WHERE id = $id"""
      ) ++ run.steps.map(step =>
        sql"""INSERT INTO agent_steps (job_id, seq, attempt, name, kind, status, output, prompt_hash, model,
                                       tokens_in, tokens_out, tokens_cache_read, tokens_cache_write, cost_usd,
                                       error, started_at, finished_at, actual_model, would_write, first_call_tokens, turns)
              VALUES ($id, ${step.checkpoint.seq}, 1, ${step.checkpoint.name}, ${step.kind.wire}, 'done',
                      ${step.checkpoint.output}::jsonb, NULL, ${step.model}, 0, 0, 0, 0, 0, NULL, now(), now(),
                      ${step.model}, NULL, NULL, NULL)"""
      ) ++ Vector(
        sql"""INSERT INTO approvals (job_id, seq, kind, subject, proposal, state, result, decided_at, creator)
              VALUES ($id, ${opened.seq}, ${opened.kind}, ${opened.subject}, ${opened.payload}::jsonb, 'open', NULL,
                      NULL, jsonb_build_object('kind', 'automated', 'plugin', 'engine', 'workflow', ${request.pipeline}::text,
                        'agent', jsonb_build_object('kind', 'model', 'definition', NULL, 'provider', NULL, 'model', NULL),
                        'surface', 'internal'))
              ON CONFLICT (job_id, seq) WHERE seq IS NOT NULL DO NOTHING""",
        sql"""UPDATE jobs SET status = 'waiting', updated_at = now(),
                progress = 'approve: approval ' || (SELECT a.id FROM approvals a WHERE a.job_id = $id AND a.seq = ${opened.seq})
                  || ' waits for a person'
              WHERE id = $id AND status = 'running'"""
      ) ++ (run.stop match
        case Stop.Open                    => Vector.empty
        case Stop.Decided(decision, note) => Vector(decided(opened, decision, note))
        case Stop.Woken(decision, note)   =>
          Vector(
            decided(opened, decision, note),
            sql"UPDATE jobs SET status = 'queued', updated_at = now() WHERE id = $id AND status = 'waiting'"
          ))

    private def decided(opened: Opened, decision: ApprovalService.Decision, note: ApprovalService.Note): Frag =
      val state = decision match
        case ApprovalService.Decision.Approve => sql"'approved'"
        case ApprovalService.Decision.Reject  => sql"'rejected'"
      sql"""UPDATE approvals SET state = $state, note = $note, result = NULL, decided_at = now()
            WHERE job_id = $id AND seq = ${opened.seq} AND state = 'open'"""

package com.histmersion
package domain.automation.agents

import domain.automation.agents.stored.{AttemptRow, SummaryRow, TraceRow}
import domain.automation.models.{Price, Spending, Usage}
import domain.automation.stored.{Failure, SpendRow}
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import kernel.boundary.db.UuidArrayDb.given
import util.database.{DatabaseProblem, Schema}
import util.database.Sql.{rows, written}
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql

final class PostgresStepRepository extends StepJournal.Repository:
  def prune(before: RunJobs.Stamp)(using WriteTx): Either[Problems, StepJournal.Pruned] =
    Right(StepJournal.Pruned.counted(sql"DELETE FROM agent_messages WHERE created_at < $before".update.written))

  def spending(run: Id[RunJobs.Row])(using ReadTx): Either[Problems, Vector[Spending.Step]] =
    sql"""SELECT ${SpendRow.columns} FROM agent_steps WHERE job_id = $run::text AND kind = 'llm'
      ORDER BY seq, attempt"""
      .query[SpendRow.Tuple]
      .rows
      .flatMap { read =>
        val steps = read.map(row => SpendRow.of(row).step)
        if steps.exists(_.isEmpty) then Left(NonEmptyVector.one(StepJournal.Refused.ModelMissing(run)))
        else Right(steps.flatten)
      }

  def summaries(runs: Vector[Id[RunJobs.Row]])(using ReadTx): Either[Problems, Map[Id[RunJobs.Row], StepSummary]] =
    if runs.isEmpty then Right(Map.empty)
    else
      sql"""SELECT ${SummaryRow.columns} FROM agent_steps
        WHERE job_id = ANY($runs::uuid[]::text[]) GROUP BY job_id ORDER BY job_id COLLATE "C""""
        .query[SummaryRow.Tuple]
        .rows
        .map(_.map(SummaryRow.decoded).toMap)

  def managed(managers: Set[RunJobs.Manager], since: RunJobs.Stamp)(using
      ReadTx
  ): Either[Problems, Map[RunJobs.Manager, StepJournal.Spent]] =
    val wanted = managers.toVector
    sql"""SELECT j.manager_id, coalesce(sum(s.cost_usd), 0), coalesce(sum(s.tokens_in + s.tokens_out), 0)::bigint
          FROM agent_steps s JOIN jobs j ON j.id = s.job_id
          WHERE j.manager_id = ANY($wanted::text[]) AND s.finished_at >= $since
          GROUP BY j.manager_id ORDER BY j.manager_id COLLATE "C""""
      .query[(RunJobs.Manager, Price.Usd, Usage.Tokens)]
      .rows
      .map(_.map((manager, usd, tokens) => manager -> StepJournal.Spent(usd = usd, tokens = tokens)).toMap)

  def attempts(run: Id[RunJobs.Row])(using ReadTx): Either[Problems, Vector[StepAttempt]] =
    for
      steps <- sql"""SELECT ${AttemptRow.columns}
                     FROM agent_steps WHERE job_id = $run::text ORDER BY seq, attempt"""
        .query[AttemptRow.Tuple]
        .rows
        .map(_.map(AttemptRow.fromTuple))
      traces <- sql"""SELECT ${TraceRow.columns}
                      FROM agent_messages WHERE job_id = $run::text ORDER BY seq, attempt, n"""
        .query[TraceRow.Tuple]
        .rows
        .map(_.map(TraceRow.fromTuple))
      decoded <- steps.foldLeft[Either[Problems, Vector[StepAttempt]]](Right(Vector.empty)) { (prior, row) =>
        for
          before <- prior
          attempt <- row
            .decoded(
              traces.filter(trace => trace.seq == row.seq && trace.attempt == row.attempt).map(_.decoded)
            )
            .left
            .map(column => NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("agent_steps"), column)))
        yield before :+ attempt
      }
    yield decoded

  def record(attempt: StepAttempt)(using WriteTx): Either[Problems, StepAttempt] =
    val checkpoint = attempt.checkpoint
    val status = StepState.wire(checkpoint.state)
    val failure =
      attempt.errorEntries.map(Failure.Document.lift.carried(_)).orElse(attempt.error.map(Failure.Document.of))
    for
      state <- status.toRight(NonEmptyVector.one(StepJournal.Refused.Unfinished(attempt.run, checkpoint.seq)))
      count = sql"""INSERT INTO agent_steps
                    (job_id, seq, attempt, name, kind, status, output, model,
                     tokens_in, tokens_out, tokens_cache_read, tokens_cache_write, cost_usd, error,
                     started_at, finished_at, actual_model, would_write, first_call_tokens, turns, prompt_hash)
                    SELECT ${attempt.run}::text,
                           (${(checkpoint.seq, attempt.attempt, checkpoint.name, attempt.kind.wire)}).*,
                           $state, ${checkpoint.output}::jsonb, ${attempt.model},
                           (${(
          attempt.usage.input,
          attempt.usage.output,
          attempt.usage.cacheRead,
          attempt.usage.cacheWrite
        )}).*,
                           ${attempt.cost}, $failure::jsonb,
                           (${(attempt.started, attempt.finished, attempt.actualModel)}).*,
                           ${attempt.wouldWrite}::jsonb,
                           (${(attempt.firstCallTokens, attempt.turns, attempt.promptHash)}).*
                    ON CONFLICT (job_id, seq, attempt) DO NOTHING""".update.written
      _ <- Either.cond(count == 1, (), NonEmptyVector.one(StepJournal.Refused.Concurrent(attempt.run, checkpoint.seq)))
      _ <- attempt.trace.foldLeft[Either[Problems, Unit]](Right(())) { (prior, message) =>
        prior.flatMap { _ =>
          val inserted = sql"""INSERT INTO agent_messages
                               (job_id, ${TraceRow.columns}, created_at)
                               SELECT ${attempt.run}::text, (${(checkpoint.seq, attempt.attempt, message.n)}).*,
                                      (${(message.role, message.content, message.tool)}).*,
                                      (${(message.input, message.result, message.latency)}).*,
                                      ${attempt.finished}""".update.written
          Either.cond(
            inserted == 1,
            (),
            NonEmptyVector.one(StepJournal.Refused.Concurrent(attempt.run, checkpoint.seq))
          )
        }
      }
    yield attempt

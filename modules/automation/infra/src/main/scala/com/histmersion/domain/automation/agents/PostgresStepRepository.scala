package com.histmersion
package domain.automation.agents

import domain.automation.agents.stored.{AttemptRow, TraceRow}
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import kernel.boundary.db.NewtypeDb.given
import util.database.{DatabaseProblem, Schema}
import util.database.Sql.{rows, written}
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql

final class PostgresStepRepository extends StepJournal.Repository:
  def attempts(run: Id[RunJobs.Row])(using ReadTx): Either[Problems, Vector[StepAttempt]] =
    for
      steps <- sql"""SELECT job_id::uuid, seq, attempt, name, kind, status, output::text, model,
                     tokens_in, tokens_out, tokens_cache_read, tokens_cache_write, cost_usd, error,
                     started_at, finished_at, actual_model, would_write::text, first_call_tokens, turns
                     FROM agent_steps WHERE job_id = $run::text ORDER BY seq, attempt""".query[AttemptRow].rows
      traces <- sql"""SELECT seq, attempt, n, role, content, tool_name, tool_input, tool_result, latency_ms
                      FROM agent_messages WHERE job_id = $run::text ORDER BY seq, attempt, n""".query[TraceRow].rows
      decoded <- steps.foldLeft[Either[Problems, Vector[StepAttempt]]](Right(Vector.empty)) { (prior, row) =>
        for
          before <- prior
          attempt <- row
            .decoded(
              traces.filter(trace => trace.seq == row.seq && trace.attempt == row.attempt).map(_.decoded)
            )
            .toRight(
              NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("agent_steps"), Schema.Column("status")))
            )
        yield before :+ attempt
      }
    yield decoded

  def record(attempt: StepAttempt)(using WriteTx): Either[Problems, StepAttempt] =
    val checkpoint = attempt.checkpoint
    val status = StepState.wire(checkpoint.state)
    for
      state <- status.toRight(NonEmptyVector.one(StepJournal.Refused.Unfinished(attempt.run, checkpoint.seq)))
      count = sql"""INSERT INTO agent_steps
                    (job_id, seq, attempt, name, kind, status, output, model,
                     tokens_in, tokens_out, tokens_cache_read, tokens_cache_write, cost_usd, error,
                     started_at, finished_at, actual_model, would_write, first_call_tokens, turns)
                    VALUES (${attempt.run}::text, ${checkpoint.seq}, ${attempt.attempt}, ${checkpoint.name},
                            ${attempt.kind.wire}, $state, ${checkpoint.output}::jsonb, ${attempt.model},
                            ${attempt.usage.input}, ${attempt.usage.output}, ${attempt.usage.cacheRead},
                            ${attempt.usage.cacheWrite}, ${attempt.cost}, ${attempt.error},
                            ${attempt.started}, ${attempt.finished}, ${attempt.actualModel},
                            ${attempt.wouldWrite}::jsonb, ${attempt.firstCallTokens}, ${attempt.turns})
                    ON CONFLICT (job_id, seq, attempt) DO NOTHING""".update.written
      _ <- Either.cond(count == 1, (), NonEmptyVector.one(StepJournal.Refused.Concurrent(attempt.run, checkpoint.seq)))
      _ <- attempt.trace.foldLeft[Either[Problems, Unit]](Right(())) { (prior, message) =>
        prior.flatMap { _ =>
          val inserted = sql"""INSERT INTO agent_messages
                               (job_id, seq, attempt, n, role, content, tool_name, tool_input, tool_result, latency_ms, created_at)
                               VALUES (${attempt.run}::text, ${checkpoint.seq}, ${attempt.attempt}, ${message.n},
                                       ${message.role}, ${message.content}, ${message.tool}, ${message.input},
                                       ${message.result}, ${message.latency}, ${attempt.finished})""".update.written
          Either.cond(
            inserted == 1,
            (),
            NonEmptyVector.one(StepJournal.Refused.Concurrent(attempt.run, checkpoint.seq))
          )
        }
      }
    yield attempt

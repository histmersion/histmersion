package com.histmersion
package domain.automation.agents.stored

import domain.automation.agents.{Checkpoint, StepAttempt, StepState}
import domain.automation.models.{ModelRef, Price, Usage}
import domain.automation.stored.Failure
import domain.kernel.entity.Id
import util.database.Schema
import util.jobs.RunJobs

import com.augustnagro.magnum.{sql, Frag}

final private[agents] case class AttemptRow(
    run: Id[RunJobs.Row],
    seq: Checkpoint.Seq,
    attempt: StepState.Attempt,
    name: Checkpoint.Name,
    kind: StepAttempt.Kind.Wire,
    status: StepState.Wire,
    output: Option[Checkpoint.Output],
    model: Option[ModelRef.Wire],
    input: Usage.Tokens,
    out: Usage.Tokens,
    cacheRead: Usage.Tokens,
    cacheWrite: Usage.Tokens,
    cost: Price.Usd,
    error: Option[Failure.Document],
    started: RunJobs.Stamp,
    finished: RunJobs.Stamp,
    actualModel: Option[ModelRef.Wire],
    wouldWrite: Option[Checkpoint.Output],
    firstCallTokens: Option[Usage.Tokens],
    turns: Option[StepAttempt.Turns],
    promptHash: Option[StepAttempt.PromptHash]
):
  def decoded(trace: Vector[StepAttempt.Message]): Either[Schema.Column, StepAttempt] =
    for
      state <- StepState.parsed(status).toRight(Schema.Column("status"))
      typed <- StepAttempt.Kind.parsed(kind).toRight(Schema.Column("kind"))
      error <- error.fold[Either[Schema.Column, Option[StepAttempt.Error]]](Right(None))(document =>
        Failure.Document.read(document).map(Some(_)).toRight(Schema.Column("error"))
      )
    yield StepAttempt(
      run,
      Checkpoint(seq, name, state, output.getOrElse(Checkpoint.Output("null"))),
      attempt,
      typed,
      model = model,
      actualModel = actualModel,
      usage = Usage(
        input = input,
        output = out,
        cacheRead = cacheRead,
        cacheWrite = cacheWrite,
        reasoning = Usage.Tokens.none
      ),
      cost,
      error,
      started = started,
      finished = finished,
      wouldWrite,
      firstCallTokens,
      turns,
      trace,
      promptHash,
      errorEntries = this.error.map(RunJobs.Entries.lift.carried(_))
    )

private[agents] object AttemptRow:
  type Tuple = (
      (Id[RunJobs.Row], Checkpoint.Seq, StepState.Attempt, Checkpoint.Name),
      (StepAttempt.Kind.Wire, StepState.Wire, Option[Checkpoint.Output], Option[ModelRef.Wire]),
      (Usage.Tokens, Usage.Tokens, Usage.Tokens, Usage.Tokens),
      (
          (Price.Usd, Option[Failure.Document], RunJobs.Stamp, RunJobs.Stamp),
          (Option[ModelRef.Wire], Option[Checkpoint.Output], Option[Usage.Tokens], Option[StepAttempt.Turns]),
          Option[StepAttempt.PromptHash]
      )
  )

  def fromTuple(tuple: Tuple): AttemptRow =
    AttemptRow(
      run = tuple._1._1,
      seq = tuple._1._2,
      attempt = tuple._1._3,
      name = tuple._1._4,
      kind = tuple._2._1,
      status = tuple._2._2,
      output = tuple._2._3,
      model = tuple._2._4,
      input = tuple._3._1,
      out = tuple._3._2,
      cacheRead = tuple._3._3,
      cacheWrite = tuple._3._4,
      cost = tuple._4._1._1,
      error = tuple._4._1._2,
      started = tuple._4._1._3,
      finished = tuple._4._1._4,
      actualModel = tuple._4._2._1,
      wouldWrite = tuple._4._2._2,
      firstCallTokens = tuple._4._2._3,
      turns = tuple._4._2._4,
      promptHash = tuple._4._3
    )

  def columns: Frag = sql"""job_id::uuid, seq, attempt, name, kind, status, output::text, model,
    tokens_in, tokens_out, tokens_cache_read, tokens_cache_write, cost_usd, error::text,
    started_at, finished_at, actual_model, would_write::text, first_call_tokens, turns, prompt_hash"""

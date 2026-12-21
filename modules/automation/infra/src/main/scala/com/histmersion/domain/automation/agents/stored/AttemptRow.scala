package com.histmersion
package domain.automation.agents.stored

import domain.automation.agents.{Checkpoint, StepAttempt, StepState}
import domain.automation.models.{ModelRef, Price, Usage}
import domain.kernel.entity.Id
import kernel.boundary.db.NewtypeDb.given
import util.jobs.RunJobs

import com.augustnagro.magnum.DbCodec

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
    error: Option[StepAttempt.Error],
    started: RunJobs.Stamp,
    finished: RunJobs.Stamp,
    actualModel: Option[ModelRef.Wire],
    wouldWrite: Option[Checkpoint.Output],
    firstCallTokens: Option[Usage.Tokens],
    turns: Option[StepAttempt.Turns]
) derives DbCodec:
  def decoded(trace: Vector[StepAttempt.Message]): Option[StepAttempt] =
    for
      state <- StepState.parsed(status)
      typed <- StepAttempt.Kind.parsed(kind)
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
      trace
    )

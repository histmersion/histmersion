package com.histmersion
package domain.automation.agents.stored

import domain.automation.agents.StepSummary
import domain.automation.models.{ModelRef, Price, Usage}
import domain.kernel.entity.Id
import util.jobs.RunJobs

import com.augustnagro.magnum.{sql, Frag}
import io.scalaland.chimney.dsl.*

private[agents] object SummaryRow:
  type Tuple =
    (Id[RunJobs.Row], (Usage.Tokens, Usage.Tokens, Usage.Tokens, Usage.Tokens), (Price.Usd, Vector[ModelRef.Wire]))

  def decoded(row: Tuple): (Id[RunJobs.Row], StepSummary) =
    row._1 -> StepSummary(
      row._2.into[Usage].withFieldConst(_.reasoning, Usage.Tokens.none).transform,
      row._3._1,
      row._3._2.toSet
    )

  def columns: Frag = sql"""job_id::uuid,
    COALESCE(SUM(tokens_in), 0)::bigint, COALESCE(SUM(tokens_out), 0)::bigint,
    COALESCE(SUM(tokens_cache_read), 0)::bigint, COALESCE(SUM(tokens_cache_write), 0)::bigint,
    COALESCE(SUM(cost_usd), 0),
    COALESCE(ARRAY_AGG(DISTINCT COALESCE(actual_model, model) COLLATE "C"
      ORDER BY COALESCE(actual_model, model) COLLATE "C")
      FILTER (WHERE COALESCE(actual_model, model) IS NOT NULL), ARRAY[]::text[])"""

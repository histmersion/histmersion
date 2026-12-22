package com.histmersion
package domain.automation.stored

import domain.automation.models.{ModelRef, Price, Spend, Spending, Usage}

import com.augustnagro.magnum.{sql, Frag}

final case class SpendRow(
    model: Option[ModelRef.Wire],
    finished: Spend.At,
    input: Usage.Tokens,
    output: Usage.Tokens,
    cacheRead: Usage.Tokens,
    cacheWrite: Usage.Tokens,
    usd: Price.Usd
):
  def step: Option[Spending.Step] = model.map(model =>
    Spending.Step(
      model,
      finished,
      Usage(
        input = input,
        output = output,
        cacheRead = cacheRead,
        cacheWrite = cacheWrite,
        reasoning = Usage.Tokens.none
      ),
      usd
    )
  )

object SpendRow:
  type Tuple = ((Option[ModelRef.Wire], Spend.At, Price.Usd), (Usage.Tokens, Usage.Tokens, Usage.Tokens, Usage.Tokens))

  def columns: Frag = sql"model, finished_at, cost_usd, tokens_in, tokens_out, tokens_cache_read, tokens_cache_write"

  def of(read: Tuple): SpendRow =
    SpendRow(
      model = read._1._1,
      finished = read._1._2,
      input = read._2._1,
      output = read._2._2,
      cacheRead = read._2._3,
      cacheWrite = read._2._4,
      usd = read._1._3
    )

package com.histmersion
package domain.automation.stored

import domain.automation.models.{ModelRef, Price, Spend, Spending, Usage}

final case class SpendRow(
    model: ModelRef.Wire,
    finished: Spend.At,
    input: Usage.Tokens,
    output: Usage.Tokens,
    cacheRead: Usage.Tokens,
    cacheWrite: Usage.Tokens,
    usd: Price.Usd
):
  def step: Spending.Step =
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

object SpendRow:
  type Tuple = ((ModelRef.Wire, Spend.At, Price.Usd), (Usage.Tokens, Usage.Tokens, Usage.Tokens, Usage.Tokens))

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

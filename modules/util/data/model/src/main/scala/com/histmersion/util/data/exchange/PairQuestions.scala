package com.histmersion
package util.data.exchange

import domain.kernel.entity.Id
import util.identity.Record

final case class PairQuestions(
    input: MergePlanner.Input,
    rows: Vector[BundlePlan.Row],
    fates: Map[Id[Record], SourceFate],
    pairs: Vector[SourcePair],
    drafts: Vector[PlanQuestions.Issue]
)

package com.histmersion
package domain.catalogue.periods

import com.histmersion.api.exchange.Bundle

import com.histmersion.api.given
import com.histmersion.util.data.{DataOwner, TableName}
import com.histmersion.util.data.exchange.{CarriedKind, ImportRank, ImportStage, RowsIn}

import hearth.kindlings.optics.syntax.*
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
private[catalogue] object PeriodsCarried:

  val periods: CarriedKind = CarriedKind.records[Bundle.Period](
    DataOwner("catalogue"),
    Bundle.Kind.Period,
    TableName("periods"),
    List(RowsIn(ImportStage.Rows, ImportRank(32), PeriodBundleRepo.periodsIn))
  )(scope => PeriodBundleRepo.periods(scope).toList)(
    p => CarriedKind.RecordsClock.of(p.updatedAt),
    (es, ls) => es.modify(_.periods).setTo(ls)
  )

  val all: List[CarriedKind] = List(periods)

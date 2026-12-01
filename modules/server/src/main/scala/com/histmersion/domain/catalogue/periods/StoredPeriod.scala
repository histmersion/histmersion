package com.histmersion
package domain.catalogue.periods

import com.histmersion.api.Dataset
import com.histmersion.api.catalogue.HistoricalPeriod
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
@tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
final private[catalogue] case class StoredPeriod(period: HistoricalPeriod, dataset: Dataset)

package com.histmersion.util.plugins

import com.histmersion.plugin.api.{Log, SourceFetcher, UpstreamBudget}

final case class FetchContext(log: Log, budgets: UpstreamBudget.Lender = UpstreamBudget.Lender.withheld)
    extends SourceFetcher.Context

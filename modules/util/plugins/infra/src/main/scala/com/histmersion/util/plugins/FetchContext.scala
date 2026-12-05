package com.histmersion.util.plugins

import com.histmersion.plugin.api.{Log, Plugin, SourceFetcher, UpstreamBudget}
import com.histmersion.util.plugins.guard.FetchMemo

final case class FetchContext(
    log: Log,
    budgets: UpstreamBudget.Lender = UpstreamBudget.Lender.withheld,
    registered: Set[Plugin.Info.Id] = Set.empty,
    memo: SourceFetcher.Memo = FetchMemo(),
    pages: SourceFetcher.Pages = SourceFetcher.Pages.withheld
) extends SourceFetcher.Context

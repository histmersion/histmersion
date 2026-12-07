package com.histmersion.util.plugins

import com.histmersion.plugin.api.{Log, Plugin, SourceFetcher, UpstreamBudget}
import com.histmersion.util.plugins.guard.FetchMemo

final class FetchContext private (
    val log: Log,
    lender: UpstreamBudget.Lender,
    val registered: Set[Plugin.Info.Id],
    cache: SourceFetcher.Memo,
    reader: SourceFetcher.Pages
) extends SourceFetcher.Context:
  def budgets: UpstreamBudget.Lender^{this} = lender
  def memo: SourceFetcher.Memo^{this} = cache
  def pages: SourceFetcher.Pages^{this} = reader

object FetchContext:
  def apply(
      log: Log,
      budgets: UpstreamBudget.Lender = UpstreamBudget.Lender.withheld,
      registered: Set[Plugin.Info.Id] = Set.empty,
      memo: SourceFetcher.Memo = FetchMemo(),
      pages: SourceFetcher.Pages = SourceFetcher.Pages.withheld
  ): FetchContext^ = new FetchContext(log, budgets, registered, memo, pages)

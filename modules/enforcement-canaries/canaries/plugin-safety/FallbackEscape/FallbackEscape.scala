package com.histmersion.plugins.fetchers

import com.histmersion.plugin.api.SourceFetcher

final class FallbackEscape:
  def read(fetcher: SourceFetcher^, work: SourceFetcher.Work, context: SourceFetcher.Context^): SourceFetcher.Fetched =
    fetcher.fetch(work, context)

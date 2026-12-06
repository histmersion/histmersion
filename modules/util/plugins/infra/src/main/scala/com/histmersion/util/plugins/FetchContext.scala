package com.histmersion.util.plugins

import com.histmersion.plugin.api.{Log, SourceFetcher}

final case class FetchContext(log: Log) extends SourceFetcher.Context

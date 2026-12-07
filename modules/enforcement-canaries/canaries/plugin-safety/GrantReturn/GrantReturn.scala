package com.histmersion.plugins.fetchers

import com.histmersion.plugin.api.{Http, Plugin}

final class GrantReturn:
  def read(context: Plugin.Context^): Http^{} = context.http

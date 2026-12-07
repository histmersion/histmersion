package com.histmersion.util.plugins.guard

import com.histmersion.plugin.api.SourceFetcher
import com.histmersion.util.plugins.PluginGeneration.*
import com.histmersion.util.plugins.Staged

final class GenerationCall:
  def read(contribution: Staged.Contribution[SourceFetcher]): SourceFetcher.Access =
    contribution.lend[SourceFetcher.Access]([C^] => (value: SourceFetcher^{C}) => value.access)

package com.histmersion.util.plugins.guard

import com.histmersion.plugin.api.SourceFetcher
import com.histmersion.util.plugins.PluginGeneration.*
import com.histmersion.util.plugins.Staged

final class GenerationReturn:
  def read(contribution: Staged.Contribution[SourceFetcher]): SourceFetcher =
    contribution.lend[SourceFetcher]([C^] => (value: SourceFetcher^{C}) => value)

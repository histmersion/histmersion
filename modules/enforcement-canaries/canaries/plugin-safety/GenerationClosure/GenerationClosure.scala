package com.histmersion.util.plugins.guard

import com.histmersion.plugin.api.SourceFetcher
import com.histmersion.util.plugins.PluginGeneration.*
import com.histmersion.util.plugins.Staged

final class GenerationClosure:
  def read(contribution: Staged.Contribution[SourceFetcher]): Function0[SourceFetcher.Access] =
    contribution.lend[Function0[SourceFetcher.Access]]([C^] => (value: SourceFetcher^{C}) => () => value.access)

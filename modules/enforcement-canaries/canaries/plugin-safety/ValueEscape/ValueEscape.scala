package com.histmersion.util.plugins.guard

import com.histmersion.plugin.api.{Plugin, SourceFetcher}
import com.histmersion.util.plugins.PluginGeneration.*
import com.histmersion.util.plugins.Staged

final class ValueEscape:
  def read(contribution: Staged.Contribution[SourceFetcher]): ValueEscape.Box.T =
    contribution.lend[ValueEscape.Box.T]([C^] => (value: SourceFetcher^{C}) => ValueEscape.Box.of(value))

object ValueEscape:
  object Box extends Plugin.Value[SourceFetcher^]

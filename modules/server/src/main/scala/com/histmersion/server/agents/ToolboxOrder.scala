package com.histmersion
package server.agents

import com.histmersion.domain.automation.workflows.{ToolContribution, ToolName}
import com.histmersion.domain.library.workflows.LibraryAgentTools
import com.histmersion.domain.research.workflows.ResearchAgentTools
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
@movesTo(FeaturePlace.Server)
object ToolboxOrder:

  val names: List[ToolName] = List(
    LibraryAgentTools.GetSource,
    LibraryAgentTools.Passages,
    LibraryAgentTools.Search,
    LibraryAgentTools.Facets,
    LibraryAgentTools.Neighbors,
    LibraryAgentTools.Query,
    ResearchAgentTools.GetArticle,
    LibraryAgentTools.Followups,
    ResearchAgentTools.CheckEdits,
    ResearchAgentTools.ArticleCoverage
  )

  def ordered(tools: List[ToolContribution]): List[ToolContribution] =
    tools.sortBy(t => names.indexOf(t.name) match { case -1 => Int.MaxValue; case i => i })

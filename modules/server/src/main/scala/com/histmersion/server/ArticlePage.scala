package com.histmersion
package server

import com.histmersion.config.*
import com.histmersion.domain.*
import com.histmersion.api.checks.FormatIssue
import com.histmersion.api.research.{Backlink, CitedSource, Coverage}
import com.histmersion.api.research.Article
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.ResearchArticles)
final case class ArticlePage(
    article: Article.Row,
    backlinks: List[Backlink],
    cited: List[CitedSource],
    formatting: List[FormatIssue] = Nil,
    coverage: Option[Coverage] = None,
    review: Option[Article.ReviewView] = None
)

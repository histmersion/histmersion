package com.histmersion
package domain.research

import com.histmersion.domain.research.articles.{ArticleMergeRules, ArticlesCarried, ArticleVersionMergeRules}
import com.histmersion.util.data.exchange.{CarriedKind, MergeRules}

object ResearchExchange:

  val carried: List[CarriedKind] = ArticlesCarried.all

  val mergeRules: List[MergeRules] = List(ArticleMergeRules, ArticleVersionMergeRules)

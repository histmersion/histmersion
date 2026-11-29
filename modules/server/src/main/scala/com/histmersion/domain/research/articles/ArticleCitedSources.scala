package com.histmersion
package domain.research.articles

import com.histmersion.domain.library.acquisition.ArticleCitations
import com.histmersion.domain.research.Slug
import com.histmersion.domain.library.Citekey
import com.histmersion.lint.{tolerated, LintRule}

final class ArticleCitedSources(articles: ArticleService) extends ArticleCitations:
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def cited(slug: Slug): List[Citekey] =
    articles.sourcesCited(slug).filter(_.title.isDefined).map(c => Citekey.assume(c.citekey.value))

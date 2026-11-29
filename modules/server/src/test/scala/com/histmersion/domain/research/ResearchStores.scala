package com.histmersion
package domain.research

import com.histmersion.domain.research.articles.ArticleService
import com.histmersion.domain.research.workflows.ReviewLedgerService

trait ResearchStores:
  def articles: ArticleService
  def ledgers: ReviewLedgerService

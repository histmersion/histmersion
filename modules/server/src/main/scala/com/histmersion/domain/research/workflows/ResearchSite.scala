package com.histmersion
package domain.research.workflows

import com.histmersion.api.automation.Goal
import com.histmersion.domain.automation.worklists.{QueueService, WorkListControllers}
import com.histmersion.domain.library.citations.CitationsControllers
import com.histmersion.domain.library.labels.LabelsControllers
import com.histmersion.domain.library.search.SearchControllers
import com.histmersion.domain.library.sources.{SourcesControllers, SourceService}
import com.histmersion.domain.research.articles.{ArticlesControllers, ArticleService}
import com.histmersion.api.Api
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
trait ResearchSite:
  def workLists: WorkListControllers
  def queues: QueueService
  def articles: ArticlesControllers
  def articleStore: ArticleService
  def ledgers: ReviewLedgerService
  def sources: SourcesControllers
  def sourceStore: SourceService
  def citations: CitationsControllers
  def search: SearchControllers
  def labels: LabelsControllers

  def goal(slug: domain.automation.Goal.Slug): Either[Api.Error, Goal]

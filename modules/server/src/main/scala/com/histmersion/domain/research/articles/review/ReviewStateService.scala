package com.histmersion
package domain.research.articles.review

import com.histmersion.api.research.ReviewGoal
import com.histmersion.domain.ArticleReviewStatus.Facts
import com.histmersion.util.database.Transactor
import com.histmersion.domain.research.Slug
import com.histmersion.domain.automation.Run
import com.histmersion.domain.ArticleReviewStatus
import com.histmersion.api.research.ReviewRound
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
@tolerated(LintRule.Service, "pending G16 (a service is a trait with Implementation and InMemory)")
trait ReviewStateService:

  def facts(slugs: List[Slug]): Map[Slug, (Facts, Option[ArticleReviewRepo.FactsRow.UpdatedAt])]

  def runStarts(runs: List[Run.Id]): Map[Run.Id, ArticleReviewStatus.RunStart]

  def goals(slug: Slug): List[ReviewGoal]

object ReviewStateService:
  def apply(db: Transactor): ReviewStateService = Implementation(db)

  final private class Implementation(db: Transactor) extends ReviewStateService:
    def facts(slugs: List[Slug]): Map[Slug, (Facts, Option[ArticleReviewRepo.FactsRow.UpdatedAt])] =
      if slugs.isEmpty then Map.empty else db.read(ArticleReviewRepo.facts(slugs))
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    def runStarts(runs: List[Run.Id]): Map[Run.Id, ArticleReviewStatus.RunStart] =
      if runs.isEmpty then Map.empty
      else db.read(ArticleReviewRepo.runStarts(runs)).map((id, at) => id -> ReviewRound.StartedAt(at))
    def goals(slug: Slug): List[ReviewGoal] = db.read(ArticleReviewRepo.goals(slug))

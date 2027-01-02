package com.histmersion
package server

import config.research.ResearchConfig
import domain.automation.subjects.{SubjectService, SubjectState}
import domain.library.search.Search
import domain.research.articles.{Article, ArticleService, ResearchState}
import domain.research.articles.review.LedgerService
import operations.registry.Answers
import server.views.{ArticleMentioning, ArticleTitles}
import util.database.SharedState
import util.settings.{Access, Roles}

object TestResearchComposition:
  def apply(
      reference: String,
      trusted: Vector[Access.Network],
      trustedAs: Roles.Name,
      answers: Answers = ResearchAnswers()
  ): ResearchComposition =
    Boot(reference, trusted, trustedAs, answers = answers).composition

  final case class Boot(
      reference: String,
      trusted: Vector[Access.Network],
      trustedAs: Roles.Name,
      articles: ArticleService = ArticleService.InMemory(SharedState(ResearchState.empty)),
      ledgers: LedgerService = LedgerService.InMemory(SharedState(ResearchState.empty)),
      subjects: SubjectService = SubjectService.InMemory(SharedState(SubjectState.empty)),
      articleFollower: Article.Rename.Follower = Article.Rename.Follower.none,
      answers: Answers = ResearchAnswers()
  ):
    val library: TestLibraryComposition.Boot = TestLibraryComposition.Boot(
      reference,
      trusted,
      trustedAs,
      mentions = ArticleMentioning(articles),
      articleTitles = ArticleTitles(articles),
      subjects = subjects,
      answers = answers
    )

    def composition: ResearchComposition^ = over(library.composition)

    def over(part: LibraryComposition^): ResearchComposition^ =
      ResearchComposition(
        library = part,
        clock = TestLibraryDefaults.clock,
        mediaTransactions = library.transactions,
        articleFollower = articleFollower,
        articles = articles,
        ledgers = ledgers,
        research = ResearchConfig(
          coverageSources = Search.Selection.Most(1000),
          coverageReasonChars = Article.Rationale.Chars(500),
          articleVersions = Article.Version.Most(20),
          articleSummaryChars = Article.Summary.Chars(80)
        ),
        acquisitionClock = TestLibraryDefaults.clock
      )

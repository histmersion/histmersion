package com.histmersion.server

import com.histmersion.domain.library.LibraryState
import com.histmersion.domain.library.sources.{ArticleMentions, Body, Source, SourceService}
import com.histmersion.domain.research.articles.{ArticleService, ResearchReferrer, ResearchState}
import com.histmersion.util.identity.Ids
import java.util.Random
import java.util.concurrent.atomic.AtomicReference

final class InMemorySourceReferralSuite extends SourceReferralContract:
  import SourceReferralContract.*

  protected def withWorld[A](refusing: Refusal)(use: World => A): A =
    val research = AtomicReference(ResearchState.empty)
    val referrers = Vector(ResearchReferrer.InMemory(research, TestComposition.clock)) ++ (refusing match
      case Refusal.None          => Vector.empty
      case Refusal.AfterResearch => Vector(Refusing()))
    use(
      World(
        sources = SourceService.InMemory(
          state = AtomicReference(LibraryState.empty),
          site = SourceService.Site(
            clock = TestComposition.clock,
            passages = TestComposition.passages,
            fullText = Body.Length(60000),
            chunk = Body.Length(4000),
            mentions = ArticleMentions.none,
            ids = Ids(TestComposition.clock, Random(67)),
            origin = TestComposition.origin
          ),
          referrers = Source.Referrer.Holding(referrers)
        ),
        articles = ArticleService.InMemory(research)
      )
    )

package com.histmersion
package domain.research.articles

import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import util.database.{SharedState, SharedTransactor}

import scala.util.NotGiven

final class InMemoryArticleServiceSuite extends ArticleServiceContract:
  protected def withService[A](fixture: ResearchFixture)(use: ArticleService => A): A =
    use(ArticleService.InMemory(SharedState(fixture.state)))

  protected def withAtomicService[A](fixture: ResearchFixture)(use: (ArticleService, SharedTransactor) => A): A =
    val state = SharedState(fixture.state)
    val transaction = new SharedTransactor:
      def atomically[B](work: => Either[Problems, B])(using NotGiven[ReadTx]): Either[Problems, B] =
        state.atomically(work)
      def readOnly[B](work: => Either[Problems, B])(using NotGiven[ReadTx]): Either[Problems, B] = state.readOnly(work)
    use(ArticleService.InMemory(state), transaction)

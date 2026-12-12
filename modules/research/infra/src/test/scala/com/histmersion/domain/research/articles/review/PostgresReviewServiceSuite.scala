package com.histmersion
package domain.research.articles.review

import domain.automation.subjects.{SubjectService, SubjectState}
import domain.kernel.creator.Creator
import domain.kernel.problem.Problems
import domain.research.articles.{ArticleService, PostgresArticleRepository, ResearchFixture, ResearchState, Slug}
import kernel.boundary.db.NewtypeDb.given
import util.database.Sql.written
import util.database.stored.StoredCreator
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql
import hearth.kindlings.optics.syntax.*

import java.util.concurrent.atomic.AtomicReference

final class PostgresReviewServiceSuite extends ReviewServiceContract:
  import ReviewServiceContract.stored
  import ReviewWorld.*

  protected def withServices[A](research: ResearchState)(use: (ArticleService, LedgerService) => A): A =
    ResearchFixture.database("research_r10_review") { database =>
      val _ = database.transactor.write(ResearchFixture(research).insert).getOrElse(fail("fixture insert"))
      use(
        ArticleService(database.transactor, PostgresArticleRepository()),
        LedgerService(database.transactor, PostgresLedgerRepository())
      )
    }

  test("a stored ledger that no longer decodes is unreadable for its review, its badge and the ledger read"):
    val kept = stored.modify(_.ledgers).setTo(Map(running -> populated))
    ResearchFixture.database("research_r10_corrupt") { database =>
      val creator = StoredCreator.written(Creator.Manual(Creator.Part.Known(Creator.Surface.Rest)))
      val broken = """{"slug": "zzrev-fresh", "entries": [{"run": "r", "round": 1, "status": "pending"}]}"""
      val inserted = database.transactor.write(
        ResearchFixture(kept).insert.map(_ => sql"""INSERT INTO review_ledgers (slug, ledger, creator)
                VALUES ($fresh, $broken::jsonb, $creator::jsonb)""".update.written)
      )
      assertEquals(inserted, Right(1))
      val ledgers = LedgerService(database.transactor, PostgresLedgerRepository())
      val service = ReviewService(
        ReviewService.Site(
          ArticleService(database.transactor, PostgresArticleRepository()),
          ledgers,
          SubjectService.InMemory(AtomicReference(SubjectState.empty))
        )
      )
      val unreadable = Left[Problems, Nothing](NonEmptyVector.one(Ledger.Problem.Unreadable(fresh)))
      assertEquals(ledgers.ledger(fresh), unreadable)
      assertEquals(ledgers.ledger(running), Right(Some(populated)))
      assertEquals(service.review(fresh), unreadable)
      assertEquals(service.badges(Set(running, fresh)), unreadable)
      assertEquals(service.review(running).map(_.badge.state), Right(Review.State.MajorsOpen))
      assertEquals(ledgers.ledger(Slug("zz-art")), Right(None))
    }

package com.histmersion
package domain.research.articles.review

import domain.automation.subjects.{AgentRun, Approval, Goal, Item, Subject, SubjectService, SubjectState}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.research.articles.{Article, ArticleService, CoverageWorld, ResearchState, Slug}
import util.database.SharedState
import util.identity.Record
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.Instant

abstract class ReviewServiceContract extends FunSuite:
  import ReviewServiceContract.*
  import ReviewWorld.*

  protected def withServices[A](research: ResearchState)(use: (ArticleService, LedgerService) => A): A

  private def reviews[A](research: ResearchState, subjects: SubjectState)(use: (ReviewService, LedgerService) => A): A =
    withServices(research) { (articles, ledgers) =>
      val automation = SubjectService.InMemory(SharedState(subjects))
      use(ReviewService(ReviewService.Site(articles, ledgers, automation)), ledgers)
    }

  private def reviewed(service: ReviewService, slug: Slug): Review =
    service.review(slug) match
      case Right(found)   => found
      case Left(problems) => fail(problems.toString)

  test("a stored ledger reads back whole; an article without one has none"):
    reviews(stored, subjects) { (_, ledgers) =>
      assertEquals(ledgers.ledger(running), Right(Some(populated)))
      assertEquals(ledgers.ledger(fresh), Right(None))
      assertEquals(ledgers.ledger(Slug("zz-art")), Right(Some(history)))
      assertEquals(
        ledgers.ledgers(Set(running, fresh, Slug("zz-art"))),
        Right(Map(running -> populated, Slug("zz-art") -> history))
      )
      assertEquals(ledgers.ledgers(Set.empty), Right(Map.empty))
    }

  test("the settled ledgers are exactly the read ledgers without an open major finding"):
    reviews(stored, subjects) { (_, ledgers) =>
      val asked = Set(running, fresh, Slug("zz-art"), Slug("zz-none"))
      val read = ledgers.ledgers(asked).fold(problems => fail(problems.toString), identity)
      assertEquals(
        ledgers.settled(asked),
        Right(read.collect { case (slug, ledger) if ledger.openMajors.isEmpty => slug }.toSet)
      )
      assert(!ledgers.settled(Set(running)).exists(_.contains(running)), "the populated review has an open major")
      assertEquals(ledgers.settled(Set.empty), Right(Set.empty))
    }

  test("a ledger put reads back whole, and a second put of the article replaces the first"):
    reviews(stored, subjects) { (_, ledgers) =>
      given Granted.ResearchWrite = Granted.ResearchWrite(Principal.Local)
      val replaced = history.modify(_.slug).setTo(fresh)
      assertEquals(ledgers.put(replaced, Creator.unrecorded), Right(replaced))
      assertEquals(ledgers.ledger(fresh), Right(Some(replaced)))
      val again = replaced.modify(_.task).setTo(Some(Ledger.Task(7)))
      assertEquals(ledgers.put(again, Creator.unrecorded), Right(again))
      assertEquals(ledgers.ledger(fresh), Right(Some(again)))
      assertEquals(ledgers.ledger(running), Right(Some(populated)))
    }

  test("the populated review: round 2 in progress, one open major, its history, goal and waiting approval"):
    reviews(stored, subjects) { (service, _) =>
      val review = reviewed(service, running)
      assertEquals(
        (review.badge.state, review.badge.label, review.badge.detail, review.badge.counts, review.badge.round),
        (
          Review.State.InReview,
          Review.Badge.Label("in review · round 2"),
          Review.Badge.Detail(
            "In review: the review panel is working on it now (round 2 of this run). Open so far: 1 MAJOR, 0 minor. " +
              "Waiting for a person: approval #1 (article-filter)."
          ),
          Review.Counts(
            openMajors = Review.Count(1),
            openMinors = Review.Count(0),
            findings = Review.Count(3),
            runs = Review.Count(2)
          ),
          Some(AgentRun.Round(2))
        )
      )
      assertEquals(
        review.rounds.map(round => (round.run, round.number, round.round, round.started, round.findings.size)),
        Vector(
          (runA, Review.RunNumber(1), Ledger.Round(1), Some(started("2026-10-01T10:00:00Z")), 2),
          (runB, Review.RunNumber(2), Ledger.Round(1), Some(started("2026-10-02T10:00:00Z")), 1)
        )
      )
      assertEquals(review.goals, subjects.goals)
      assertEquals(review.approvals, subjects.approvals)
      assertEquals(review.item, subjects.items.headOption)
    }

  test("an article no review touched is unreviewed, with nothing else"):
    reviews(stored, subjects) { (service, _) =>
      val review = reviewed(service, fresh)
      assertEquals(
        (review.badge.state, review.item, review.rounds, review.goals, review.approvals),
        (Review.State.Unreviewed, None, Vector.empty, Vector.empty, Vector.empty)
      )
    }

  test("an old slug reviews the article it names now; an unknown one is missing"):
    reviews(stored, subjects) { (service, _) =>
      assertEquals(service.review(Slug("zzrev-old")).map(_.slug), Right(running))
      assertEquals(
        service.review(Slug("zzrev-nothing")),
        Left[Problems, Review](NonEmptyVector.one(Article.Problem.Missing(Slug("zzrev-nothing"))))
      )
    }

  test("badges are read for many articles at once, each as its own review would show it"):
    reviews(stored, subjects) { (service, _) =>
      val found = service.badges(Set(running, fresh, Slug("zz-art")))
      assertEquals(
        found,
        Right(
          Set(running, fresh, Slug("zz-art"))
            .map(slug => slug -> service.review(slug).map(_.badge).getOrElse(fail(s"no review of $slug")))
            .toMap
        )
      )
      assertEquals(found.map(_.get(Slug("zz-art")).map(_.state)), Right(Some(Review.State.MajorsOpen)))
      assertEquals(service.badges(Set.empty), Right(Map.empty))
    }

  test("a cancelled item counts as no item: the ledger decides the badge, the item is still shown"):
    val cancelled = subjects.items
      .map(_.modify(_.status).setTo(Item.Status.Cancelled).modify(_.outcome).setTo(Some(Item.Outcome("cancelled"))))
      .headOption
      .getOrElse(fail("no item"))
    reviews(stored, subjects.modify(_.items).setTo(Vector(cancelled))) { (service, _) =>
      val review = reviewed(service, running)
      assertEquals(review.item, Some(cancelled))
      assertEquals((review.badge.state, review.badge.round), (Review.State.MajorsOpen, None))
    }

  test("a goal linked as a source or a decided approval is not the article's"):
    val state = subjects
      .modify(_.links)
      .using(_ :+ Goal.Link(Goal.Slug("zzrev-other"), Goal.Link.Kind.Source, Subject("zzrev-fresh")))
      .modify(_.goals)
      .using(_ :+ Goal(Goal.Slug("zzrev-other"), Goal.Title("Another"), Goal.Status.Planned))
      .modify(_.approvals)
      .using(_.map(_.modify(_.state).setTo(Approval.State("approved"))))
    reviews(stored, state) { (service, _) =>
      assertEquals(reviewed(service, fresh).goals, Vector.empty)
      assertEquals(reviewed(service, running).approvals, Vector.empty)
    }

object ReviewServiceContract:
  import ReviewWorld.*

  private def uid(low: Long): Id[Record] =
    Id.v7[Record](Instant.parse("2026-12-11T23:24:36Z"), Id.Random(high = 21L, low = low))

  private def article(slug: Slug, low: Long): Article =
    CoverageWorld.walls
      .modify(_.slug)
      .setTo(slug)
      .modify(_.uid)
      .setTo(uid(low))
      .modify(_.filter)
      .setTo(None)
      .modify(_.reasons)
      .setTo(Map.empty)

  def stored: ResearchState =
    val articles = Vector(article(running, 1L), article(fresh, 2L), article(Slug("zz-art"), 3L))
    ResearchState(
      articles = articles.map(found => found.slug -> found).toMap,
      aliases = Map(Slug("zzrev-old") -> running),
      links = Set.empty,
      critiques = Vector.empty,
      versions = Vector.empty,
      issued = None,
      ledgers = Map(running -> populated, Slug("zz-art") -> history)
    )

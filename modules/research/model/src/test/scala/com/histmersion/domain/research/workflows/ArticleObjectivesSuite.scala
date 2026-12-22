package com.histmersion
package domain.research.workflows

import domain.automation.subjects.{AgentRun, Item, Subject}
import domain.research.articles.Slug
import domain.research.articles.review.Ledger
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.Instant

final class ArticleObjectivesSuite extends FunSuite:
  private def finding(severity: Ledger.Severity): Ledger.Finding =
    Ledger.Finding(
      id = Ledger.Finding.Id("R1"),
      reviewer = Ledger.Reviewer.Rules,
      severity = severity,
      kind = Ledger.Finding.Kind("date"),
      where = Ledger.Finding.Where("Intro"),
      quote = Ledger.Finding.Quote(""),
      issue = Ledger.Finding.Issue("a problem"),
      fix = Ledger.Finding.Fix("fix it"),
      evidence = Vector.empty,
      escalated = Ledger.Escalated.Regular,
      pair = None
    )

  private def ledger(slug: Slug, open: Vector[Ledger.Severity], status: Ledger.Status): Ledger =
    Ledger(
      slug = slug,
      entries = open.map(severity =>
        Ledger.Entry(
          finding = finding(severity),
          run = AgentRun.Id("run-1"),
          round = Ledger.Round(1),
          status = status,
          claimed = Ledger.Claimed.Open,
          notFixed = None,
          reopened = Ledger.Entry.Reopened(0),
          closed = None,
          notFixedCount = Ledger.Entry.NotFixedCount(0),
          deferred = None
        )
      ),
      lessons = Vector.empty,
      task = None
    )

  private def item(target: Subject, status: Item.Status): Item =
    Item(
      id = Item.Id(1L),
      manager = Item.Manager("review"),
      kind = Item.Kind("article-review"),
      target = target,
      status = status,
      outcome = None,
      attempts = Item.Attempts(1),
      run = None,
      updated = Item.Time.lift.carried(Moment.at("2026-12-22T00:00:00Z"))
    )

  private object Moment extends Newtype[Instant, Pure]:
    def at(text: String): T = carry(Instant.parse(text))

  private val clean = Slug("zq-clean")
  private val majors = Slug("zq-majors")
  private val minors = Slug("zq-minors")
  private val queued = Slug("zq-queued")
  private val closed = Slug("zq-closed")
  private val done = Slug("zq-done")

  private val ledgers = Map(
    clean -> ledger(clean, Vector.empty, Ledger.Status.Open),
    majors -> ledger(majors, Vector(Ledger.Severity.Major), Ledger.Status.Open),
    minors -> ledger(minors, Vector(Ledger.Severity.Minor), Ledger.Status.Open),
    queued -> ledger(queued, Vector.empty, Ledger.Status.Open),
    closed -> ledger(closed, Vector(Ledger.Severity.Major), Ledger.Status.Fixed),
    done -> ledger(done, Vector.empty, Ledger.Status.Open)
  )

  test("an article passes with a ledger and no open MAJOR, unless its review is pending, held or active"):
    val items = Vector(
      item(Subject("zq-queued"), Item.Status.Pending),
      item(Subject("zq-done"), Item.Status.Done),
      item(Subject("zq-clean"), Item.Status.Cancelled)
    )
    assertEquals(ArticleObjectives.passed(ledgers, items), Set(clean, minors, closed, done))

  test("an article without a ledger never passes, and a busy review holds every kind of status it can be in"):
    assertEquals(ArticleObjectives.passed(Map.empty, Vector.empty), Set.empty[Slug])
    Vector(Item.Status.Pending, Item.Status.Held, Item.Status.Active).foreach { status =>
      assertEquals(ArticleObjectives.passed(ledgers, Vector(item(Subject("zq-clean"), status))).contains(clean), false)
    }
    Vector(Item.Status.Done, Item.Status.Stopped, Item.Status.Failed, Item.Status.Cancelled).foreach { status =>
      assertEquals(ArticleObjectives.passed(ledgers, Vector(item(Subject("zq-clean"), status))).contains(clean), true)
    }

package com.histmersion
package domain.research.workflows

import domain.automation.agents.Checkpoint
import domain.automation.subjects.AgentRun
import domain.research.articles.{Article, Slug}
import domain.research.articles.review.Ledger
import kernel.Newtype

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

final class ReviewArticleSuite extends FunSuite:
  private object Typed extends Newtype[String, Pure]:
    def of(text: String): T = carry(text)

  private def body(text: String): Article.Body = Article.Body.lift.carried(Typed.of(text))

  private def run: AgentRun.Id = AgentRun.Id("6a1f0c2e-0000-4000-8000-000000000001")

  private def finding(
      reviewer: Ledger.Reviewer,
      severity: Ledger.Severity,
      quote: Ledger.Finding.Quote
  ): Ledger.Finding =
    Ledger.Finding(
      id = Ledger.Finding.Id(""),
      reviewer = reviewer,
      severity = severity,
      kind = Ledger.Finding.Kind("date"),
      where = Ledger.Finding.Where("Background"),
      quote = quote,
      issue = Ledger.Finding.Issue("a problem"),
      fix = Ledger.Finding.Fix("fix it"),
      evidence = Vector.empty,
      escalated = Ledger.Escalated.Regular,
      pair = None
    )

  test("the step names are master's, numbered by pass"):
    val two = Ledger.Round(2)
    assertEquals(
      Vector(
        ReviewArticle.Step.ledger,
        ReviewArticle.Step.snapshot(two),
        ReviewArticle.Step.mechanical(two),
        ReviewArticle.Step.panel(Ledger.Reviewer.Rules, two),
        ReviewArticle.Step.panel(Ledger.Reviewer.ColdReader, two),
        ReviewArticle.Step.panel(Ledger.Reviewer.Skeptic, two),
        ReviewArticle.Step.ledger(two),
        ReviewArticle.Step.merge(two),
        ReviewArticle.Step.proposals(two),
        ReviewArticle.Step.fixer(two),
        ReviewArticle.Step.patch(two),
        ReviewArticle.Step.recheck(Ledger.Reviewer.Rules, two),
        ReviewArticle.Step.recheck(Ledger.Reviewer.ColdReader, two),
        ReviewArticle.Step.recheck(Ledger.Reviewer.Skeptic, two),
        ReviewArticle.Step.record
      ),
      Vector(
        "ledger",
        "snapshot-2",
        "mechanical-2",
        "rules-2",
        "cold-reader-2",
        "skeptic-2",
        "ledger-2",
        "merge-2",
        "proposals-2",
        "fixer-2",
        "patch-2",
        "rules-check-2",
        "cold-reader-check-2",
        "skeptic-check-2",
        "record"
      ).map(name => Checkpoint.Name.lift.carried(Typed.of(name)))
    )

  test("the merged result lists code's findings first, then each reviewer's by number; a deferred MAJOR counts minor"):
    val ledger = Ledger(slug = Slug("zq-tin"), entries = Vector.empty, lessons = Vector.empty, task = None)
      .absorbed(
        Vector(
          finding(Ledger.Reviewer.Skeptic, Ledger.Severity.Major, Ledger.Finding.Quote("the skeptic's first passage")),
          finding(Ledger.Reviewer.Rules, Ledger.Severity.Minor, Ledger.Finding.Quote("the rules' first passage")),
          finding(Ledger.Reviewer.Mechanical, Ledger.Severity.Minor, Ledger.Finding.Quote("code found this one"))
        ),
        run,
        Ledger.Round(1)
      )
      .ledger
    val merged = ReviewArticle.Merged.of(ledger, Ledger.Round(1), ReviewArticle.Merged.Panel.none, Some(run))
    assertEquals(
      merged.findings.map(_.id),
      Vector(Ledger.Finding.Id("M1"), Ledger.Finding.Id("R1"), Ledger.Finding.Id("S1"))
    )
    assertEquals(merged.verdict, ReviewArticle.Verdict.Major)
    assertEquals(merged.majors.map(_.id), Vector(Ledger.Finding.Id("S1")))
    val held = ledger.modify(_.entries).using(_.map(entry => entry.modify(_.deferred).setTo(Some(run))))
    val closing = ReviewArticle.Merged.of(held, Ledger.Round(3), ReviewArticle.Merged.Panel.none, Some(run))
    assertEquals(closing.deferred, Vector(Ledger.Finding.Id("S1")))
    assertEquals(closing.verdict, ReviewArticle.Verdict.Minor)
    assertEquals(closing.majors, Vector.empty)
    assertEquals(closing.findings.map(_.severity), merged.findings.map(_.severity))
    val other = ReviewArticle.Merged.of(held, Ledger.Round(3), ReviewArticle.Merged.Panel.none, None)
    assertEquals(other.verdict, ReviewArticle.Verdict.Major)

  test("law: an unchanged body has no edited passage, whatever its margin"):
    Vector("", "# Tin\n\nOne.\n\nTwo.", "A\r\n\r\nB\n \nC").foreach { text =>
      Vector(0, 1, 3).foreach { wide =>
        val margin = ReviewArticle.Edited.Margin.lift.carried(Wide.of(wide))
        assertEquals(
          ReviewArticle.Edited.of(before = body(text), after = body(text), margin = margin),
          ReviewArticle.Edited(Vector.empty, Vector.empty)
        )
      }
    }

  test("an edited paragraph is shown with its neighbours under its heading; a deleted one is listed as removed"):
    val before = body("# Tin\n\nOne.\n\nTwo.\n\nThree.\n\n## Copper\n\nFour.\n\nFive.\n\nGone.")
    val after = body("# Tin\n\nOne.\n\nTwo, revised.\n\nThree.\n\n## Copper\n\nFour.\n\nFive.")
    val edited = ReviewArticle.Edited.of(before = before, after = after, margin = ReviewArticle.Edited.Margin(1))
    assertEquals(
      edited.passages,
      Vector(
        ReviewArticle.Edited.Passage(
          Some(ReviewArticle.Edited.Heading("Tin")),
          ReviewArticle.Edited.Paragraph("One.\n\nTwo, revised.\n\nThree.")
        )
      )
    )
    assertEquals(
      edited.removed,
      Vector(ReviewArticle.Edited.Paragraph("Two."), ReviewArticle.Edited.Paragraph("Gone."))
    )
    assertEquals(edited.text, body("One.\n\nTwo, revised.\n\nThree."))
    val inserted = ReviewArticle.Edited.of(
      before = before,
      after = body("# Tin\n\nOne.\n\nTwo.\n\nThree.\n\n## Copper\n\nFour.\n\nNew.\n\nFive.\n\nGone."),
      margin = ReviewArticle.Edited.Margin(0)
    )
    assertEquals(
      inserted.passages,
      Vector(
        ReviewArticle.Edited
          .Passage(Some(ReviewArticle.Edited.Heading("Copper")), ReviewArticle.Edited.Paragraph("New."))
      )
    )
    assertEquals(inserted.removed, Vector.empty)

  private object Wide extends Newtype[Int, Pure]:
    def of(number: Int): T = carry(number)

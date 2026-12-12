package com.histmersion
package domain.research.articles.review

import domain.automation.subjects.AgentRun
import domain.research.articles.Slug
import domain.research.stored.LedgerStored

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class LedgerStoredSuite extends FunSuite:
  import ReviewWorld.*

  private def master: String =
    """{"slug": "zzrev-running", "task": null, "entries": [{"run": "zzrev-run-a", "round": 1, "closed": {"by": "fixer",
      | "run": "zzrev-run-a", "note": "the record supports the sentence", "quote": "", "round": 1, "citekey": null},
      | "status": "rejected", "claimed": false, "finding": {"id": "R1", "fix": "", "kind": "undefined-term", "pair": null,
      | "quote": "", "where": "Background", "problem": "a decorative citation", "evidence": [], "reviewer": "rules",
      | "severity": "major", "escalated": false}, "deferred": null, "notFixed": null, "reopened": 0, "notFixedCount": 0},
      | {"run": "zzrev-run-a", "round": 1, "closed": {"by": "cold-reader", "run": "zzrev-run-a", "note": "", "quote": "",
      | "round": 2, "citekey": null}, "status": "fixed", "claimed": false, "finding": {"id": "C1", "fix": "",
      | "kind": "undefined-term", "pair": null, "quote": "", "where": "Background", "problem": "term not defined",
      | "evidence": [], "reviewer": "cold-reader", "severity": "minor", "escalated": false}, "deferred": null,
      | "notFixed": null, "reopened": 0, "notFixedCount": 0}, {"run": "zzrev-run-b", "round": 1, "closed": null,
      | "status": "open", "claimed": false, "finding": {"id": "S1", "fix": "", "kind": "undefined-term", "pair": null,
      | "quote": "", "where": "Background", "problem": "a critique is missing", "evidence": [], "reviewer": "skeptic",
      | "severity": "major", "escalated": false}, "deferred": null, "notFixed": null, "reopened": 0, "notFixedCount": 0}],
      | "lessons": []}""".stripMargin

  private def stated(finding: Ledger.Finding, issue: Ledger.Finding.Issue): Ledger.Finding =
    finding
      .modify(_.where)
      .setTo(Ledger.Finding.Where("Background"))
      .modify(_.quote)
      .setTo(Ledger.Finding.Quote(""))
      .modify(_.fix)
      .setTo(Ledger.Finding.Fix(""))
      .modify(_.issue)
      .setTo(issue)

  test("master's populated ledger reads whole: three findings over two runs, closures and notes as stored"):
    val read = LedgerStored.ledger(master).getOrElse(fail("master's ledger did not read"))
    assertEquals(
      read,
      populated
        .modify(_.entries)
        .using(entries =>
          Vector(
            entries(0)
              .modify(_.finding)
              .using(stated(_, Ledger.Finding.Issue("a decorative citation")))
              .modify(_.closed)
              .setTo(
                Some(
                  Ledger.Closure(
                    by = Ledger.Closure.By("fixer"),
                    round = Ledger.Round(1),
                    run = runA,
                    note = Some(Ledger.Closure.Note("the record supports the sentence")),
                    quote = Some(Ledger.Closure.Quote("")),
                    citekey = None
                  )
                )
              ),
            entries(1)
              .modify(_.finding)
              .using(stated(_, Ledger.Finding.Issue("term not defined")))
              .modify(_.closed)
              .setTo(
                Some(
                  Ledger.Closure(
                    by = Ledger.Closure.By("cold-reader"),
                    round = Ledger.Round(2),
                    run = runA,
                    note = Some(Ledger.Closure.Note("")),
                    quote = Some(Ledger.Closure.Quote("")),
                    citekey = None
                  )
                )
              ),
            entries(2).modify(_.finding).using(stated(_, Ledger.Finding.Issue("a critique is missing")))
          )
        )
    )

  test("every ledger reads back as it was written: findings, evidence, pairs, closures, lessons and the task"):
    val rich = history.modify(_.entries).using(_ :+ entry(evidenced, run = second, round = Ledger.Round(2)))
    Vector(history, rich, populated, Ledger(Slug("zz-empty"), Vector.empty, Vector.empty, None)).foreach { ledger =>
      assertEquals(LedgerStored.ledger(LedgerStored.written(ledger)), Some(ledger))
    }

  test("an older ledger without the fields master defaulted reads with master's defaults"):
    val older =
      """{"slug": "zz-art", "entries": [{"run": "r1", "round": 1, "finding": {"id": "R1", "reviewer": "rules",
        | "severity": "major", "kind": "", "where": "", "quote": "", "problem": "p", "fix": ""}}]}""".stripMargin
    assertEquals(
      LedgerStored.ledger(older),
      Some(
        Ledger(
          slug = Slug("zz-art"),
          entries = Vector(
            entry(
              Ledger.Finding(
                id = Ledger.Finding.Id("R1"),
                reviewer = Ledger.Reviewer.Rules,
                severity = Ledger.Severity.Major,
                kind = Ledger.Finding.Kind(""),
                where = Ledger.Finding.Where(""),
                quote = Ledger.Finding.Quote(""),
                issue = Ledger.Finding.Issue("p"),
                fix = Ledger.Finding.Fix(""),
                evidence = Vector.empty,
                escalated = Ledger.Escalated.Regular,
                pair = None
              ),
              run = AgentRun.Id("r1"),
              round = Ledger.Round(1)
            )
          ),
          lessons = Vector.empty,
          task = None
        )
      )
    )

  test("a ledger that does not decode is unreadable, never an empty history"):
    Vector(
      "",
      "not json",
      "{}",
      "[]",
      """{"slug": "Not A Slug", "entries": []}""",
      """{"slug": "zz-art", "entries": [{"run": "r1", "round": 1, "status": "pending", "finding": {"id": "R1",
        | "reviewer": "rules", "severity": "major", "kind": "", "where": "", "quote": "", "problem": "p",
        | "fix": ""}}]}""".stripMargin,
      """{"slug": "zz-art", "entries": [{"run": "r1", "round": 1, "finding": {"id": "R1", "reviewer": "editor",
        | "severity": "major", "kind": "", "where": "", "quote": "", "problem": "p", "fix": ""}}]}""".stripMargin,
      """{"slug": "zz-art", "entries": [{"run": "r1", "round": 1, "finding": {"id": "R1", "reviewer": "rules",
        | "severity": "blocker", "kind": "", "where": "", "quote": "", "problem": "p", "fix": ""}}]}""".stripMargin,
      """{"slug": "zz-art", "entries": [{"run": "r1", "finding": {"id": "R1", "reviewer": "rules",
        | "severity": "major", "kind": "", "where": "", "quote": "", "problem": "p", "fix": ""}}]}""".stripMargin,
      """{"slug": "zz-art", "lessons": [{"text": "t", "source": "hunch", "run": "r1", "round": 1}]}"""
    ).foreach(document => assertEquals(LedgerStored.ledger(document), None, document))

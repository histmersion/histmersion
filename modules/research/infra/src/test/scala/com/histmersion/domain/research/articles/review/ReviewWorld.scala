package com.histmersion
package domain.research.articles.review

import domain.automation.subjects.{AgentRun, Approval, Goal, Item, Subject, SubjectState}
import domain.library.Citekey
import domain.research.articles.Slug
import kernel.Newtype

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.Instant

object ReviewWorld:
  private object Moment extends Newtype[Instant, Pure]:
    def at(text: String): T = carry(Instant.parse(text))

  def started(text: String): AgentRun.Start = AgentRun.Start.lift.carried(Moment.at(text))
  def updated(text: String): Item.Time = Item.Time.lift.carried(Moment.at(text))

  def first: AgentRun.Id = AgentRun.Id("f6ab9fa2-e87c-81f0-98bc-de62a7eb2f59")
  def second: AgentRun.Id = AgentRun.Id("6025c753-7a4c-04dd-8ac3-22285ab559dc")

  def finding(id: Ledger.Finding.Id, reviewer: Ledger.Reviewer, severity: Ledger.Severity): Ledger.Finding =
    Ledger.Finding(
      id = id,
      reviewer = reviewer,
      severity = severity,
      kind = Ledger.Finding.Kind("undefined-term"),
      where = Ledger.Finding.Where("Background ¶2"),
      quote = Ledger.Finding.Quote("a quote"),
      issue = Ledger.Finding.Issue("a problem"),
      fix = Ledger.Finding.Fix("a fix"),
      evidence = Vector.empty,
      escalated = Ledger.Escalated.Regular,
      pair = None
    )

  def entry(finding: Ledger.Finding, run: AgentRun.Id, round: Ledger.Round): Ledger.Entry =
    Ledger.Entry(
      finding = finding,
      run = run,
      round = round,
      status = Ledger.Status.Open,
      claimed = Ledger.Claimed.Open,
      notFixed = None,
      reopened = Ledger.Entry.Reopened(0),
      closed = None,
      notFixedCount = Ledger.Entry.NotFixedCount(0),
      deferred = None
    )

  def closure(by: Ledger.Closure.By, round: Ledger.Round, run: AgentRun.Id, note: Ledger.Closure.Note): Ledger.Closure =
    Ledger.Closure(by = by, round = round, run = run, note = Some(note), quote = None, citekey = None)

  def history: Ledger = Ledger(
    slug = Slug("zz-art"),
    entries = Vector(
      entry(
        finding(Ledger.Finding.Id("R1"), Ledger.Reviewer.Rules, Ledger.Severity.Major),
        run = first,
        round = Ledger.Round(1)
      ).modify(_.status)
        .setTo(Ledger.Status.Fixed)
        .modify(_.closed)
        .setTo(Some(closure(Ledger.Closure.By("rules"), Ledger.Round(2), first, Ledger.Closure.Note("fixed in ¶2")))),
      entry(
        finding(Ledger.Finding.Id("S1"), Ledger.Reviewer.Skeptic, Ledger.Severity.Major),
        run = first,
        round = Ledger.Round(1)
      ).modify(_.status)
        .setTo(Ledger.Status.Rejected)
        .modify(_.closed)
        .setTo(
          Some(
            closure(
              Ledger.Closure.By("fixer"),
              Ledger.Round(1),
              second,
              Ledger.Closure.Note("the record says otherwise")
            )
          )
        ),
      entry(
        finding(Ledger.Finding.Id("C1"), Ledger.Reviewer.ColdReader, Ledger.Severity.Minor),
        run = first,
        round = Ledger.Round(2)
      ),
      entry(
        finding(Ledger.Finding.Id("M1"), Ledger.Reviewer.Mechanical, Ledger.Severity.Major),
        run = second,
        round = Ledger.Round(1)
      ).modify(_.deferred)
        .setTo(Some(second))
        .modify(_.reopened)
        .setTo(Ledger.Entry.Reopened(1))
    ),
    lessons = Vector(
      Ledger.Lesson(
        text = Ledger.Lesson.Text("check the record first"),
        source = Ledger.Lesson.Source.Rejection,
        run = first,
        round = Ledger.Round(1)
      )
    ),
    task = Some(Ledger.Task(12))
  )

  def evidenced: Ledger.Finding =
    finding(Ledger.Finding.Id("S2"), Ledger.Reviewer.Skeptic, Ledger.Severity.Major)
      .modify(_.evidence)
      .setTo(
        Vector(
          Ledger.Evidence(
            citekey = Citekey("zralpha1990_walls"),
            offset = Some(Ledger.Evidence.Offset(120)),
            quote = Ledger.Evidence.Quote("raised around 1490 BC"),
            ratio = Ledger.Evidence.Ratio(0.97)
          )
        )
      )
      .modify(_.escalated)
      .setTo(Ledger.Escalated.Escalated)
      .modify(_.pair)
      .setTo(Some(Ledger.Pair(src = Citekey("zrbeta2001_harbour"), dst = Citekey("zralpha1990_walls"))))

  def running: Slug = Slug("zzrev-running")
  def fresh: Slug = Slug("zzrev-fresh")
  def runA: AgentRun.Id = AgentRun.Id("zzrev-run-a")
  def runB: AgentRun.Id = AgentRun.Id("zzrev-run-b")

  def populated: Ledger = Ledger(
    slug = running,
    entries = Vector(
      entry(
        finding(Ledger.Finding.Id("R1"), Ledger.Reviewer.Rules, Ledger.Severity.Major),
        run = runA,
        round = Ledger.Round(1)
      ).modify(_.status)
        .setTo(Ledger.Status.Rejected)
        .modify(_.closed)
        .setTo(
          Some(
            closure(Ledger.Closure.By("fixer"), Ledger.Round(1), runA, Ledger.Closure.Note("the record supports it"))
          )
        ),
      entry(
        finding(Ledger.Finding.Id("C1"), Ledger.Reviewer.ColdReader, Ledger.Severity.Minor),
        run = runA,
        round = Ledger.Round(1)
      ).modify(_.status)
        .setTo(Ledger.Status.Fixed)
        .modify(_.closed)
        .setTo(Some(closure(Ledger.Closure.By("cold-reader"), Ledger.Round(2), runA, Ledger.Closure.Note("")))),
      entry(
        finding(Ledger.Finding.Id("S1"), Ledger.Reviewer.Skeptic, Ledger.Severity.Major),
        run = runB,
        round = Ledger.Round(1)
      )
    ),
    lessons = Vector.empty,
    task = None
  )

  def subjects: SubjectState = SubjectState(
    items = Vector(
      Item(
        id = Item.Id(1L),
        manager = Review.manager,
        kind = Review.kind,
        target = Subject("zzrev-running"),
        status = Item.Status.Active,
        outcome = None,
        attempts = Item.Attempts(2),
        run = Some(runB),
        updated = updated("2026-12-11T23:24:36.399923Z")
      )
    ),
    steps = Vector(
      AgentRun.Step(runB, AgentRun.Step.Name("ledger")),
      AgentRun.Step(runB, AgentRun.Step.Name("snapshot-1")),
      AgentRun.Step(runB, AgentRun.Step.Name("snapshot-2"))
    ),
    runs = Vector(AgentRun(runA, started("2026-10-01T10:00:00Z")), AgentRun(runB, started("2026-10-02T10:00:00Z"))),
    goals = Vector(Goal(Goal.Slug("zzrev-goal"), Goal.Title("Zz review goal"), Goal.Status.Compiled)),
    links = Vector(Goal.Link(Goal.Slug("zzrev-goal"), Goal.Link.Kind.Article, Subject("zzrev-running"))),
    approvals = Vector(
      Approval(Approval.Id(1L), Review.Waiting.Filter.kind, Subject("zzrev-running"), Approval.State.open)
    ),
    autopilot = SubjectState.empty.autopilot,
    ingested = Vector.empty
  )

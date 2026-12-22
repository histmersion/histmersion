package com.histmersion
package domain.automation.approvals

import domain.automation.subjects.{Approval, OpenWork, Proposal, Subject}
import domain.kernel.creator.Creator

import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class ProposalWritingSuite extends FunSuite:
  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-22T09:00:00Z"), ZoneOffset.UTC)
  private def record(kind: Approval.Kind, subject: Subject, payload: ApprovalService.Payload): ApprovalService.Record =
    ApprovalService.Record(
      id = Approval.Id(11L),
      proposed = ApprovalService.Proposed(kind, subject, None, None, payload),
      state = DecisionState.Open,
      creator = Creator.unrecorded,
      created = ApprovalService.At.now(clock),
      decided = None,
      note = None,
      result = None
    )

  test("new source proposals use the retained reader for status changes and directed edges with evidence"):
    val proposals = StoredProposals()
    Vector(
      ApprovalService.SourceProposal(
        Approval.Kind("status-change"),
        Subject("zqsource"),
        status = Some(OpenWork.Text("contested")),
        edgeKind = None,
        target = None,
        evidence = Some(OpenWork.Text("a reason")),
        quote = Some(OpenWork.Text("an exact quote"))
      ),
      ApprovalService.SourceProposal(
        Approval.Kind("edge"),
        Subject("zqsource"),
        status = None,
        edgeKind = Some(OpenWork.Text("superseded_by")),
        target = Some(Subject("zqnew")),
        evidence = Some(OpenWork.Text("followups: evidence")),
        quote = None
      )
    ).foreach { value =>
      proposals.read(record(value.kind, value.citekey, proposals.source(value))) match
        case Right(ApprovalService.Content.Source(decoded)) => assertEquals(decoded, value)
        case _ => fail("the retained source reader must accept the new writer")
    }

  test("a goal plan retains nested goals, works, dropped reasons and approved done-definition text"):
    val proposals = StoredProposals()
    val value = OpenWork.Plan(
      goal = Subject("zq-goal"),
      rationale = OpenWork.Text("Done when the revised chronology is supported."),
      subGoals = Vector(
        OpenWork.SubGoal(
          Subject("zq-child"),
          OpenWork.Text("A child"),
          Some(OpenWork.Text("Check the dates.")),
          Vector(OpenWork.Text("chronology"))
        )
      ),
      queries = Vector(OpenWork.Text("Zq chronology")),
      works = Vector(
        OpenWork.Work(
          Subject("10.5555/zq.work"),
          Some(OpenWork.Text("A work")),
          Some(OpenWork.Number(2001)),
          Vector(OpenWork.Text("Zqauthor")),
          Some(Subject("zqheld")),
          OpenWork.Flag(literal = true),
          OpenWork.Flag(literal = false),
          OpenWork.Text("tests the dating")
        )
      ),
      dropped = Vector(OpenWork.Text("10.5555/zq.retracted: retracted"))
    )
    proposals.read(record(Approval.Kind("goal-plan"), value.goal, proposals.plan(value))) match
      case Right(ApprovalService.Content.Plan(decoded)) => assertEquals(decoded, value)
      case _                                            => fail("the retained plan reader must accept the new writer")

  test("a null goal plan or one naming another approval subject is refused"):
    val proposals = StoredProposals()
    val plan = OpenWork.Plan(
      Subject("zq-goal"),
      OpenWork.Text("why"),
      Vector.empty,
      queries = Vector.empty,
      Vector.empty,
      dropped = Vector.empty
    )
    assert(proposals.read(record(Approval.Kind("goal-plan"), Subject("zq-other"), proposals.plan(plan))).isLeft)
    assert(proposals.read(record(Approval.Kind("goal-plan"), plan.goal, ApprovalService.Payload("null"))).isLeft)

  test("the retained source payload shape is still readable and its rewrite preserves every proposal field"):
    val proposals = StoredProposals()
    val stored = ApprovalService.Payload(
      """{"kind":"edge","citekey":"zqsource","edgeKind":"refutes","target":"zqtarget","evidence":"the old context","quote":"the old quote"}"""
    )
    val first = record(Approval.Kind("edge"), Subject("zqsource"), stored)
    proposals.read(first) match
      case Right(ApprovalService.Content.Source(value)) =>
        assertEquals(value.evidence, Some(OpenWork.Text("the old context")))
        assertEquals(value.quote, Some(OpenWork.Text("the old quote")))
        proposals.read(record(first.proposed.kind, first.proposed.subject, proposals.source(value))) match
          case Right(ApprovalService.Content.Source(decoded)) => assertEquals(decoded, value)
          case _                                              => fail("the rewritten proposal must retain its meaning")
      case _ => fail("the original payload must remain readable")

  test("subject proposals written for filters and article plans are read back and rewritten byte for byte"):
    val proposals = StoredProposals()
    val selection = Proposal.Selection(
      query = Some(OpenWork.Text("zq bronze")),
      topics = Vector(OpenWork.Text("metallurgy")),
      tags = Vector.empty,
      status = Vector.empty,
      places = Vector.empty,
      authors = Vector.empty,
      from = Some(OpenWork.Number(-1200)),
      to = None,
      extraQueries = Vector(OpenWork.Text("zq tin"))
    )
    val filter = Proposal.Filter(
      Proposal.Filtered(
        slug = Subject("zq-article"),
        filter = selection,
        rationale = OpenWork.Text("the article's sources"),
        total = OpenWork.Number(12),
        cited = OpenWork.Number(3),
        citedIn = OpenWork.Number(2),
        missed = Vector(Subject("zqmissed")),
        sample = Vector(Subject("zqsample"))
      )
    )
    val plan = Proposal.Articles(
      Proposal.Planned(
        goal = Subject("zq-goal"),
        rationale = OpenWork.Text("two articles"),
        articles = Vector(
          Proposal.Article(
            slug = Subject("zq-new"),
            title = OpenWork.Text("A new article"),
            kind = OpenWork.Text("concept"),
            filter = selection,
            why = OpenWork.Text("uncovered"),
            hits = OpenWork.Number(7),
            overlap = Proposal.Ratio(0.25),
            overlapWith = Some(Subject("zq-old"))
          )
        ),
        dropped = Vector(
          OpenWork
            .Issue(OpenWork.Text("Content"), OpenWork.Text("Answer"), OpenWork.Text("taken"), OpenWork.Actor.Owner),
          OpenWork.Issue(OpenWork.Text("Run"), OpenWork.Text("Halted"), OpenWork.Text("quota"), OpenWork.Actor.Agents)
        )
      )
    )
    Vector(Approval.Kind("article-filter") -> filter, Approval.Kind("article-plan") -> plan).foreach { (kind, value) =>
      val written = proposals.subject(value)
      proposals.read(record(kind, Subject("zq"), written)) match
        case Right(ApprovalService.Content.Subject(decoded)) => assertEquals(proposals.subject(decoded), written)
        case _                                               => fail("the subject reader must accept the new writer")
    }
    proposals.read(record(Approval.Kind("article-plan"), Subject("zq"), proposals.subject(plan))) match
      case Right(ApprovalService.Content.Subject(Proposal.Articles(decoded))) =>
        assertEquals(decoded.dropped.map(_.actor), Vector(OpenWork.Actor.Owner, OpenWork.Actor.Agents))
      case _ => fail("the plan's dropped reasons must keep who acts on them")

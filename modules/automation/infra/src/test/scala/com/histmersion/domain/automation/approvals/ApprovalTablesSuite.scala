package com.histmersion
package domain.automation.approvals

import domain.automation.subjects.{Approval, Subject}
import domain.kernel.creator.Creator
import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector

import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class ApprovalTablesSuite extends FunSuite:
  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-23T09:00:00Z"), ZoneOffset.UTC)

  private def record(kind: Approval.Kind, payload: ApprovalService.Payload): ApprovalService.Record =
    ApprovalService.Record(
      id = Approval.Id(291L),
      proposed = ApprovalService.Proposed(kind, Subject("zz-goal"), None, None, payload),
      state = DecisionState.Open,
      creator = Creator.unrecorded,
      created = ApprovalService.At.now(clock),
      decided = None,
      note = None,
      result = None
    )

  test("N1: the data check counts approvals by their row and their proposal, read strictly"):
    val unreadable: Either[Problems, ApprovalService.Record] =
      Left(NonEmptyVector.one(ApprovalService.Refused.Unreadable(Approval.Id(1L))))
    val stringDropped = record(
      Approval.Kind("article-plan"),
      ApprovalService.Payload(
        """{"goal":"zz-goal","rationale":"r","articles":[],"dropped":["zz-other: a near duplicate"]}"""
      )
    )
    val rewritten = record(
      Approval.Kind("article-plan"),
      ApprovalService.Payload(
        """{"goal":"zz-goal","rationale":"r","articles":[],"dropped":[{"group":"Content","case":"Text","text":"zz-other","data":null}]}"""
      )
    )
    val report = ApprovalTables.counted(
      Iterator(Right(rewritten), Right(stringDropped), unreadable, Right(rewritten)),
      StoredProposals()
    )
    assertEquals(report.read, 2L)
    assertEquals(
      report.refused,
      Map(
        ApprovalTables.Refusal.Proposal(Approval.Kind("article-plan")) -> 1L,
        ApprovalTables.Refusal.Row -> 1L
      )
    )

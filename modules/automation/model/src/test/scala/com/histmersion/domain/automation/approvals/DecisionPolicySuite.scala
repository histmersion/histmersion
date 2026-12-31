package com.histmersion
package domain.automation.approvals

import domain.automation.subjects.{Approval, OpenWork, Subject}
import domain.kernel.creator.Creator
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}

final class DecisionPolicySuite extends FunSuite:
  private val kind = Approval.Kind("goal-plan")
  private val other = Approval.Kind("article-plan")
  private val at = ApprovalService.At.now(Clock.fixed(Instant.parse("2026-12-20T23:59:00Z"), ZoneOffset.UTC))

  test("the clock is stored at the adopted database's microsecond precision on both twins"):
    val clock = Clock.fixed(Instant.parse("2026-12-20T23:59:00.123456789Z"), ZoneOffset.UTC)
    assertEquals(
      ApprovalService.At.now(clock),
      ApprovalService.At.lift.carried(Time.of(Instant.parse("2026-12-20T23:59:00.123456Z")))
    )

  test("law: a decision is final and every failed effect settles failed"):
    for
      initial <- DecisionState.values
      decision <- ApprovalService.Decision.values
      success <- Vector(false, true)
      again <- ApprovalService.Decision.values
      second <- Vector(false, true)
    do
      val first = DecisionState.settled(initial, decision, success)
      assert(first != DecisionState.Open)
      assertEquals(DecisionState.settled(first, again, second), first)
      if initial == DecisionState.Open && decision == ApprovalService.Decision.Approve && !success then
        assertEquals(first, DecisionState.Failed)

  test("law: automatic and person buckets are exhaustive, disjoint, and require mode, authority and no hold"):
    for
      automatic <- Vector(Set.empty[Approval.Kind], Set(kind), Set(other), Set(kind, other))
      authority <- Vector(Set.empty[Approval.Kind], Set(kind), Set(other), Set(kind, other))
      held <- Vector(Set.empty[Approval.Kind], Set(kind), Set(other), Set(kind, other))
    do
      val policy = DecisionPolicy(automatic = automatic, held = held, authority = authority, autoWait = None)
      Vector(kind, other).foreach { chosen =>
        assertEquals(
          policy.actor(chosen) == OpenWork.Actor.Agents,
          automatic(chosen) && authority(chosen) && !held(chosen)
        )
        assert(Set(OpenWork.Actor.Agents, OpenWork.Actor.Owner)(policy.actor(chosen)))
      }

  test("a held automatic approval's deadline is based on creation; manual and terminal approvals have none"):
    val policy = DecisionPolicy(
      automatic = Set(kind),
      held = Set(kind),
      authority = Set(kind),
      autoWait = Some(Duration.ofMinutes(2))
    )
    val row = ApprovalService
      .Record(
        Approval.Id(1),
        ApprovalService.Proposed(kind, Subject("goal"), None, None, ApprovalService.Payload("{}")),
        DecisionState.Open,
        Creator.unrecorded,
        at,
        None,
        None,
        None
      )
      .outline
    assertEquals(
      policy.deadline(row),
      Some(ApprovalService.At.lift.carried(Time.of(Instant.parse("2026-12-21T00:01:00Z"))))
    )
    assertEquals(
      DecisionPolicy(automatic = Set.empty, held = Set.empty, authority = Set.empty, autoWait = policy.autoWait)
        .deadline(row),
      None
    )
    assertEquals(
      DecisionPolicy(automatic = Set(kind), held = Set.empty, authority = Set(kind), autoWait = None).deadline(row),
      None
    )
    DecisionState.values.filterNot(_ == DecisionState.Open).foreach { terminal =>
      val decided = ApprovalService.Outline(
        id = row.id,
        kind = row.kind,
        subject = row.subject,
        run = row.run,
        seq = row.seq,
        details = row.details,
        state = terminal,
        creator = row.creator,
        created = row.created,
        decided = Some(at),
        note = None,
        result = None
      )
      assertEquals(policy.deadline(decided), None)
    }

  private object Time extends Newtype[Instant, Pure]:
    def of(value: Instant): T = carry(value)

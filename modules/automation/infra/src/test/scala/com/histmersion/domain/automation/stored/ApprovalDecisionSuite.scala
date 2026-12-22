package com.histmersion
package domain.automation.stored

import domain.automation.agents.{ApprovalCheckpoint, Checkpoint, RunApprovals}
import domain.automation.approvals.ApprovalService
import domain.automation.subjects.Approval

import munit.FunSuite

final class ApprovalDecisionSuite extends FunSuite:
  test("the canonical approval checkpoint preserves the decision, id and Unicode note"):
    val codec = ApprovalCheckpoint.codec
    val decision =
      RunApprovals.Decided(RunApprovals.Approved.yes, Some(Approval.Id(7L)), Some(ApprovalService.Note("checked é😀")))
    assertEquals(codec.read(codec.write(decision)), Right(decision))
    assertEquals(codec.write(decision), Checkpoint.Output("""{"approved":true,"approval":7,"note":"checked é😀"}"""))

  test("dry decisions keep absent identifiers and malformed stored shapes are refused"):
    val codec = ApprovalCheckpoint.codec
    val decision = RunApprovals.Decided(RunApprovals.Approved.no, None, None)
    assertEquals(codec.read(codec.write(decision)), Right(decision))
    assert(codec.read(Checkpoint.Output("""{"approved":"yes","approval":7,"note":null}""")).isLeft)
    assert(codec.read(Checkpoint.Output("[]")).isLeft)

package com.histmersion
package api.automation.approvals

import api.kernel.Markdown
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.Instant

final class ApprovalDigestLineSuite extends FunSuite:
  import ApprovalDigestLineSuite.{Moment, Text}

  private def at: Approval.At = Approval.At.lift.carried(Moment.of(Instant.parse("2026-12-23T10:00:00Z")))

  private def empty: Approval.Digest = Approval.Digest(at, Approval.Count(0), Vector.empty)

  private def open: Approval.Digest = Approval.Digest(
    at,
    Approval.Count(1),
    Vector(
      Approval.Group(
        kind = Approval.Word("article-plan"),
        decidedBy = Approval.Word("person"),
        count = Approval.Count(1),
        oldest = at,
        ids = Vector.empty,
        subjects = Vector.empty
      )
    )
  )

  test("nothing open and nothing held: the digest says nothing waits"):
    assertEquals(Text.of(Approval.line(empty, Approval.Count(0))), "approval digest: nothing waits for a person")
    assertEquals(Text.of(Approval.line(empty)), Text.of(Approval.line(empty, Approval.Count(0))))

  test("manager items held for a person are counted, with or without open approvals"):
    val held = Text.of(Approval.line(empty, Approval.Count(3)))
    assert(held.contains("3 manager item(s) held for a person"), held)
    val both = Text.of(Approval.line(open, Approval.Count(2)))
    assert(both.contains("article-plan 1"), both)
    assert(both.contains("2 manager item(s) held for a person"), both)
    assert(!Text.of(Approval.line(open)).contains("held for a person"))

object ApprovalDigestLineSuite:
  private object Moment extends Newtype[Instant, Pure]:
    def of(instant: Instant): Moment.T = carry(instant)

  private object Text extends Newtype[String, Pure]:
    def of(markdown: Markdown): String = unwrap(lift.carried(markdown))

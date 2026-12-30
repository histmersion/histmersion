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

  private def empty: Approval.Digest = Approval.Digest(
    at = at,
    total = Approval.Count(0),
    kinds = Vector.empty,
    heldForPerson = Approval.Count(0),
    lastWritten = None,
    goalPlansWait = None
  )

  private def open: Approval.Digest = Approval.Digest(
    at = at,
    total = Approval.Count(1),
    heldForPerson = Approval.Count(0),
    lastWritten = None,
    goalPlansWait = None,
    kinds = Vector(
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

  test("the digest's Markdown says the held items, the last worklog digest and why goal plans wait, as master's did"):
    val quiet = Text.of(Approval.markdown(open))
    assert(!quiet.contains("held for a person") && !quiet.contains("last written") && !quiet.contains("**"), quiet)
    val full = Text.of(
      Approval.markdown(
        Approval.Digest(
          at = at,
          total = open.total,
          kinds = open.kinds,
          heldForPerson = Approval.Count(2),
          lastWritten = Some(at),
          goalPlansWait = Some(Approval.Word("waiting: 6 goals with an approved plan are unfinished"))
        )
      )
    )
    assert(full.contains("- 2 manager item(s) held for a person"), full)
    assert(full.contains("- the daily digest was last written to the worklog at 2026-12-23T10:00:00Z"), full)
    assert(
      full.contains("- **waiting: 6 goals with an approved plan are unfinished**; a person may still approve one"),
      full
    )

object ApprovalDigestLineSuite:
  private object Moment extends Newtype[Instant, Pure]:
    def of(instant: Instant): Moment.T = carry(instant)

  private object Text extends Newtype[String, Pure]:
    def of(markdown: Markdown): String = unwrap(lift.carried(markdown))

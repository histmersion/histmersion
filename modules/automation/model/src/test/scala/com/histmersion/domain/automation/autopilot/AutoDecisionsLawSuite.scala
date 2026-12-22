package com.histmersion
package domain.automation.autopilot

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class AutoDecisionsLawSuite extends FunSuite:
  import AutoDecisionsLawSuite.*

  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(2_000), property)
    assert(result.passed, result.status.toString)

  test("law: the scaled cap is master's, at least the base up to the ceiling, and none when the base is none"):
    holds(Prop.forAll(Gen.choose(-2, 50), Gen.choose(-5, 5_000), Gen.choose(-100, 2_000), Gen.choose(-2, 200)) {
      (base, backlog, perMille, ceiling) =>
        val rules = AutoDecisions(
          AutoDecisions.Mode.Automatic,
          perDay = count(base),
          share(perMille),
          ceiling = count(ceiling)
        )
        val cap = Counted.raw(rules.cap(count(backlog)))
        val master =
          if base <= 0 then 0
          else if perMille <= 0 then base
          else base.max((backlog.max(0) * perMille + 999) / 1000).min(ceiling.max(0))
        cap == master && (base <= 0 || perMille <= 0 || base > ceiling || cap >= base)
    })

  test("law: manual mode never decides, a missing authority refuses, a drain decides nothing, the cap bounds the day"):
    holds(
      Prop.forAll(
        Gen.oneOf(AutoDecisions.Mode.values.toSeq),
        Gen.oneOf(AutoDecisions.Authority.values.toSeq),
        Gen.oneOf(AutoDecisions.Drainage.values.toSeq),
        Gen.choose(0, 30),
        Gen.choose(0, 30)
      ) { (mode, authority, drain, today, base) =>
        val rules = AutoDecisions(mode, perDay = count(base), share(0), ceiling = count(100))
        val verdict = rules.verdict(authority, drain, decidedToday = count(today), backlog = count(0))
        val decides = verdict == AutoDecisions.Verdict.Decide
        decides == (mode == AutoDecisions.Mode.Automatic && authority == AutoDecisions.Authority.Held &&
          drain == AutoDecisions.Drainage.Working && today < base.max(0)) &&
        (mode != AutoDecisions.Mode.Manual || verdict == AutoDecisions.Verdict.Leave(AutoDecisions.Reason.Manual))
      }
    )

  test("law: a drain is recorded once, when nothing is queued or running, and stays recorded"):
    holds(Prop.forAll(Gen.oneOf(AutoDecisions.Drainage.values.toSeq), Gen.choose(0, 3), Gen.choose(0, 3)) {
      (drain, queued, running) =>
        val next = AutoDecisions.Drainage.after(drain, queued = count(queued), running = count(running))
        val expected = drain match
          case AutoDecisions.Drainage.Working  => AutoDecisions.Drainage.Working
          case AutoDecisions.Drainage.Drained  => AutoDecisions.Drainage.Drained
          case AutoDecisions.Drainage.Draining =>
            if queued == 0 && running == 0 then AutoDecisions.Drainage.Drained else AutoDecisions.Drainage.Draining
        next == expected && AutoDecisions.Drainage.after(next, queued = count(queued), running = count(running)) == next
    })

object AutoDecisionsLawSuite:
  def count(raw: Int): AutoDecisions.Count = Counted.count(raw)
  def share(raw: Int): AutoDecisions.Share = Counted.share(raw)

  object Counted extends Newtype[Int, Pure]:
    def count(raw: Int): AutoDecisions.Count = AutoDecisions.Count.lift.carried(carry(raw))
    def share(raw: Int): AutoDecisions.Share = AutoDecisions.Share.lift.carried(carry(raw))
    def raw(count: AutoDecisions.Count): Int = unwrap(lift.carried(count))

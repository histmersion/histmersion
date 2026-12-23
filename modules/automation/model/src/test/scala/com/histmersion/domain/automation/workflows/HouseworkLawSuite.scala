package com.histmersion
package domain.automation.workflows

import domain.automation.autopilot.{AutoDecisions, AutopilotPolicy, AutopilotService}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import java.time.{Duration, Instant}

final class HouseworkLawSuite extends FunSuite:
  import HouseworkLawSuite.*

  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(1_000), property)
    assert(result.passed, result.status.toString)

  test("law: periodic housework is due exactly from the period boundary on, never before"):
    holds(Prop.forAll(Gen.choose(1, 240), Gen.choose(0, 10_000), Gen.choose(-500, 500)) { (every, start, offset) =>
      val last = Raw.at(start)
      val now = Raw.atInstant(Raw.instant(start).plus(Duration.ofHours(every.toLong)).plusSeconds(offset.toLong))
      val due =
        Housework.periodic(facts(now, Some(last), AutopilotService.Switch.On, Housework.Quiet.Idle), Raw.hours(every))
      due == (if offset >= 0 then Housework.Due.Now else Housework.Due.Later)
    })

  test("law: off, or a period of zero hours or fewer, is never due, whatever was stamped"):
    holds(Prop.forAll(Gen.choose(-48, 240), Gen.option(Gen.choose(0, 10_000)), Gen.choose(0, 20_000)) {
      (every, last, now) =>
        val off = facts(Raw.at(now), last.map(Raw.at), AutopilotService.Switch.Off, Housework.Quiet.Idle)
        val zero = facts(Raw.at(now), last.map(Raw.at), AutopilotService.Switch.On, Housework.Quiet.Idle)
        Housework.periodic(off, Raw.hours(every)) == Housework.Due.Later &&
        (every > 0 || Housework.periodic(zero, Raw.hours(every)) == Housework.Due.Later)
    })

  test("law: busy turns a due periodic housework into a wait with the reason, and never makes one due"):
    holds(Prop.forAll(Gen.choose(1, 240), Gen.option(Gen.choose(0, 10_000)), Gen.choose(0, 20_000)) {
      (every, last, now) =>
        val why = Housework.Note("a backup is still running")
        val idle = facts(Raw.at(now), last.map(Raw.at), AutopilotService.Switch.On, Housework.Quiet.Idle)
        val busy = facts(Raw.at(now), last.map(Raw.at), AutopilotService.Switch.On, Housework.Quiet.Busy(why))
        (Housework.periodic(idle, Raw.hours(every)), Housework.periodic(busy, Raw.hours(every))) match
          case (Housework.Due.Now, Housework.Due.Waits(reason)) => reason == why
          case (Housework.Due.Later, Housework.Due.Later)       => true
          case _                                                => false
    })

  test("never stamped and on, periodic housework is due at once"):
    val due = Housework.periodic(
      facts(Raw.at(0), None, AutopilotService.Switch.On, Housework.Quiet.Idle),
      Raw.hours(24)
    )
    assertEquals(due, Housework.Due.Now)

object HouseworkLawSuite:
  private def facts(
      now: AutopilotService.At,
      last: Option[AutopilotService.At],
      switch: AutopilotService.Switch,
      quiet: Housework.Quiet
  ): Housework.Facts =
    Housework.Facts(now, last, switch, AutoDecisions.Drainage.Working, quiet)

  object Raw extends Newtype[Int, Pure]:
    def hours(value: Int): AutopilotPolicy.Hours = AutopilotPolicy.Hours.lift.carried(carry(value))
    def instant(hour: Int): Instant = Instant.parse("2026-12-01T00:00:00Z").plus(Duration.ofHours(hour.toLong))
    def at(hour: Int): AutopilotService.At = atInstant(instant(hour))
    def atInstant(instant: Instant): AutopilotService.At = AutopilotService.At.lift.carried(Instants.of(instant))

  object Instants extends Newtype[Instant, Pure]:
    def of(raw: Instant): Instants.T = carry(raw)

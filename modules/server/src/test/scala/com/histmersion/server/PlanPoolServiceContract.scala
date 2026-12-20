package com.histmersion
package server

import domain.automation.models.{
  ModelRef,
  ModelSettings,
  PlanFloors,
  PlanPool,
  PlanPoolService,
  PlanReading,
  PlanStanding,
  Spend
}

import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

import scala.util.Random

trait PlanPoolServiceContract extends FunSuite:
  protected def withPools[A](use: PlanPoolService => A): A

  private def at(instant: String): Spend.At = Spend.At.now(Clock.fixed(Instant.parse(instant), ZoneOffset.UTC))

  private val fiveHour = PlanReading.Kind("five_hour")
  private val sevenDay = PlanReading.Kind("seven_day")

  private def reading(kind: PlanReading.Kind, used: Int, observed: String, model: Option[ModelRef.Model]): PlanReading =
    PlanReading(
      window = PlanReading.Window(PlanReading.Limit("claude"), kind, model),
      used = PlanReading.Percent.of(BigDecimal(used)),
      resetsAt = Some(at("2026-12-21T00:00:00Z")),
      rejected = PlanReading.Rejected.Accepted,
      observedAt = at(observed),
      source = PlanReading.Source.Probe
    )

  test("readings: the newest per window wins, an older observation never overwrites it, in any order"):
    val batch = Vector(
      reading(kind = fiveHour, used = 40, observed = "2026-12-20T10:00:00Z", model = None),
      reading(kind = fiveHour, used = 70, observed = "2026-12-20T11:00:00Z", model = None),
      reading(kind = fiveHour, used = 10, observed = "2026-12-20T09:00:00Z", model = None),
      reading(kind = sevenDay, used = 30, observed = "2026-12-20T09:00:00Z", model = None),
      reading(kind = sevenDay, used = 20, observed = "2026-12-20T09:00:00Z", model = Some(ModelRef.Model("gpt-5")))
    )
    val expected = PlanReading.newest(batch)
    (0 until 6).foreach { seed =>
      withPools { pools =>
        Random(seed.toLong)
          .shuffle(batch)
          .foreach(one => assertEquals(pools.record(PlanPool.ClaudePlan, Vector(one)), Right(())))
        assertEquals(pools.readings(PlanPool.ClaudePlan), Right(expected))
        assertEquals(pools.readings(PlanPool.ChatgptPlan), Right(Vector.empty))
      }
    }

  test("a reading observed at the same moment keeps the more used one, so ties do not depend on order"):
    val one = reading(kind = fiveHour, used = 40, observed = "2026-12-20T10:00:00Z", model = None)
    val other = reading(kind = fiveHour, used = 60, observed = "2026-12-20T10:00:00Z", model = None)
    Vector(Vector(one, other), Vector(other, one)).foreach { order =>
      withPools { pools =>
        order.foreach(each => assertEquals(pools.record(PlanPool.ClaudePlan, Vector(each)), Right(())))
        assertEquals(pools.readings(PlanPool.ClaudePlan), Right(Vector(other)))
      }
    }

  test("the hold, the floors saved over config and reset, and the provider's refusal with its plan type"):
    withPools { pools =>
      assertEquals(pools.state(PlanPool.ClaudePlan), Right(PlanStanding.State.none))
      assertEquals(pools.hold(PlanPool.ClaudePlan, PlanStanding.Held.Held), Right(PlanStanding.Held.Held))
      val floors = PlanFloors.Spec.floors(PlanFloors.Spec("five_hour=30, seven_day=20")).getOrElse(fail("floors"))
      assertEquals(pools.floorsSet(PlanPool.ClaudePlan, floors), Right(floors))
      val refusal = PlanStanding.Refusal(PlanStanding.Reason("usage limit reached"), Some(at("2026-12-20T15:00:00Z")))
      assertEquals(pools.refuse(PlanPool.ClaudePlan, Some(refusal), Some(PlanStanding.PlanType("max"))), Right(()))
      assertEquals(
        pools.state(PlanPool.ClaudePlan),
        Right(
          PlanStanding.State(
            PlanStanding.Held.Held,
            Some(floors.spec),
            Some(refusal),
            Some(PlanStanding.PlanType("max"))
          )
        )
      )
      assertEquals(pools.refuse(PlanPool.ClaudePlan, None, None), Right(()))
      assertEquals(pools.floorsReset(PlanPool.ClaudePlan), Right(ModelSettings.Reset.Removed))
      assertEquals(pools.floorsReset(PlanPool.ClaudePlan), Right(ModelSettings.Reset.Unchanged))
      assertEquals(pools.hold(PlanPool.ClaudePlan, PlanStanding.Held.Free), Right(PlanStanding.Held.Free))
      assertEquals(
        pools.state(PlanPool.ClaudePlan),
        Right(PlanStanding.State(PlanStanding.Held.Free, None, None, Some(PlanStanding.PlanType("max"))))
      )
      assertEquals(pools.state(PlanPool.ChatgptPlan), Right(PlanStanding.State.none))
    }

  test("refresh attempts: counted since a moment, the last one the latest"):
    withPools { pools =>
      def attempt(instant: String, result: PlanPoolService.Result) =
        PlanPoolService.Attempt(
          at(instant),
          PlanPoolService.Mode.Probe,
          PlanPoolService.Trigger.Pick,
          result,
          PlanPoolService.Detail("five_hour 40% used")
        )
      val first = attempt("2026-12-19T23:00:00Z", PlanPoolService.Result.Read)
      val second = attempt("2026-12-20T08:00:00Z", PlanPoolService.Result.Failed)
      val third = attempt("2026-12-20T09:00:00Z", PlanPoolService.Result.Read)
      Vector(first, third, second).foreach(each => assertEquals(pools.attempted(PlanPool.ClaudePlan, each), Right(())))
      assertEquals(
        pools.attempts(PlanPool.ClaudePlan, at("2026-12-20T00:00:00Z")),
        Right(PlanPoolService.Attempts(PlanPoolService.Count(2), Some(third)))
      )
      assertEquals(
        pools.attempts(PlanPool.ChatgptPlan, at("2026-12-20T00:00:00Z")),
        Right(PlanPoolService.Attempts(PlanPoolService.Count(0), None))
      )
    }

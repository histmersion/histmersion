package com.histmersion
package domain.automation.models

import domain.kernel.problem.Problems
import util.database.SharedMemory
import util.nonempty.NonEmptyVector
import util.runtime.{Live, Scope, SingleFlight}

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import java.time.{Clock, Instant, ZoneId, ZoneOffset}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicInteger, AtomicReference}

final class PlanRefreshLawSuite extends FunSuite:
  final private class FakeClock(start: Instant) extends Clock:
    private val now = AtomicReference(start)
    def advance(seconds: Long): Unit =
      val _ = now.updateAndGet(_.plusSeconds(seconds))
    def getZone: ZoneId = ZoneOffset.UTC
    override def withZone(zone: ZoneId): Clock = this
    def instant: Instant = now.get()

  final private class Scripted(
      clock: Clock,
      login: PlanRefresh.Login,
      used: Int,
      fails: Boolean,
      gate: Option[AtomicBoolean]
  ) extends PlanRefresh.Reader:
    private val reads = AtomicInteger(0)
    def count: Int = reads.get()
    def login(pool: PlanPool): PlanRefresh.Login = login
    def read(pool: PlanPool): Either[Problems, PlanRefresh.Taken] =
      val _ = reads.incrementAndGet()
      gate.foreach(open => while !open.get() do ())
      if fails then Left(NonEmptyVector.one(Spending.Problem.Unconfigured))
      else Right(PlanRefresh.Taken(Vector(reading(used, Spend.At.now(clock))), None, None))

  private def reading(used: Int, observed: Spend.At): PlanReading =
    PlanReading(
      window = PlanReading.Window(PlanReading.Limit("claude"), PlanReading.Kind("five_hour"), None),
      used = PlanReading.Percent.of(BigDecimal(used)),
      resetsAt = None,
      rejected = PlanReading.Rejected.Accepted,
      observedAt = observed,
      source = PlanReading.Source.Probe
    )

  private val floors = PlanFloors.Spec.floors(PlanFloors.Spec("five_hour=25")).getOrElse(fail("floors"))

  private def settings(mode: PlanRefresh.Mode): Live[PlanRefresh.Settings] = Live.fixed(
    PlanRefresh.Settings(
      claude = PlanRefresh.PoolSettings(floors, mode),
      chatgpt = PlanRefresh.PoolSettings(floors, mode),
      default = PlanFloors.Floor.of(10),
      margin = PlanFloors.Floor.of(10),
      gap = PlanRefresh.Seconds(600L),
      poll = PlanRefresh.Seconds(60L),
      cooldown = PlanRefresh.Seconds(3_600L)
    )
  )

  private def pools: PlanPoolService = PlanPoolService.InMemory(SharedMemory().cell(PlanPoolService.Pools.none))

  private def start: Instant = Instant.parse("2026-12-20T12:00:00Z")

  private def blocked(view: PlanRefresh.View): Boolean = view.standing.use == PlanStanding.Use.Blocked

  test("single flight: concurrent picks wanting the same pool take ONE reading, and every one sees it"):
    val result = Test.check(
      Test.Parameters.default.withMinSuccessfulTests(400),
      Prop.forAllNoShrink(Gen.choose(2, 16)) { threads =>
        val clock = FakeClock(start)
        val gate = AtomicBoolean(false)
        val entered = AtomicInteger(0)
        val reader = Scripted(clock, PlanRefresh.Login.Present, used = 40, fails = false, gate = Some(gate))
        val refresh = PlanRefresh(pools, reader, settings(PlanRefresh.Mode.Auto), clock)
        val views = Scope.supervisedWith(refresh) {
          val asked = (1 to threads).toVector.map(_ =>
            Scope.fork {
              val _ = entered.incrementAndGet()
              refresh.standing(PlanPool.ClaudePlan, None, PlanPoolService.Trigger.Pick)
            }
          )
          while entered.get() < threads do ()
          gate.set(true)
          asked.map(_.join())
        }
        val unseen = views.filterNot(view =>
          view.exists(_.standing.windows.map(_.reading.used) == Vector(PlanReading.Percent.of(BigDecimal(40))))
        )
        Prop(
          reader.count == 1 && unseen.isEmpty
        ) :| s"reads ${reader.count}, unseen ${unseen.length}, failed ${unseen.count(_.isLeft)}"
      }
    )
    assert(result.passed, result.status.toString)

  test("single flight: at most one run of a key is ever in flight, and every waiter takes a leader's answer"):
    val result = Test.check(
      Test.Parameters.default.withMinSuccessfulTests(60),
      Prop.forAll(Gen.choose(2, 24), Gen.choose(1, 3)) { (callers, keys) =>
        val flights = SingleFlight[Int, Int]()
        val inFlight = AtomicReference(Map.empty[Int, Int])
        val worst = AtomicInteger(0)
        val runs = AtomicInteger(0)
        val taken = Scope.supervised {
          (1 to callers).toVector
            .map(caller =>
              Scope.fork {
                val key = caller % keys
                flights.run(key) {
                  val now = inFlight.updateAndGet(map => map.updated(key, map.getOrElse(key, 0) + 1))
                  val _ = worst.accumulateAndGet(now.getOrElse(key, 0), Math.max)
                  val answer = runs.incrementAndGet()
                  val _ = inFlight.updateAndGet(map => map.updated(key, map.getOrElse(key, 0) - 1))
                  answer
                }
              }
            )
            .map(_.join())
        }
        val led = taken.filter(_.role == SingleFlight.Role.Led).map(_.answer).toSet
        worst.get() <= 1 && led.size == runs.get() &&
        taken.filter(_.role == SingleFlight.Role.Joined).forall(joined => led.contains(joined.answer))
      }
    )
    assert(result.passed, result.status.toString)

  test("no reading yet: the pool is read before its first use; a failed read is retried only after stale-minutes"):
    val clock = FakeClock(start)
    val reader = Scripted(clock, PlanRefresh.Login.Present, used = 40, fails = true, gate = None)
    val refresh = PlanRefresh(pools, reader, settings(PlanRefresh.Mode.Auto), clock)
    val _ = refresh.standing(PlanPool.ClaudePlan, None, PlanPoolService.Trigger.Pick)
    val _ = refresh.standing(PlanPool.ClaudePlan, None, PlanPoolService.Trigger.Pick)
    assertEquals(reader.count, 1)
    clock.advance(601L)
    val _ = refresh.standing(PlanPool.ClaudePlan, None, PlanPoolService.Trigger.Pick)
    assertEquals(reader.count, 2)

  test("a stale reading is refreshed before the pick; a fresh one below its floor pauses with no refresh"):
    val clock = FakeClock(start)
    val shared = pools
    val reader = Scripted(clock, PlanRefresh.Login.Present, used = 50, fails = false, gate = None)
    val refresh = PlanRefresh(shared, reader, settings(PlanRefresh.Mode.Auto), clock)
    assertEquals(shared.record(PlanPool.ClaudePlan, Vector(reading(70, Spend.At.now(clock)))), Right(()))
    clock.advance(700L)
    val after = refresh.standing(PlanPool.ClaudePlan, None, PlanPoolService.Trigger.Pick).getOrElse(fail("view"))
    assertEquals(reader.count, 1)
    assert(!blocked(after))
    assertEquals(shared.record(PlanPool.ClaudePlan, Vector(reading(90, Spend.At.now(clock)))), Right(()))
    val below = refresh.standing(PlanPool.ClaudePlan, None, PlanPoolService.Trigger.Pick).getOrElse(fail("view"))
    assert(blocked(below))
    assertEquals(reader.count, 1)

  test("no login, a hold, or refresh off: nothing is read"):
    val clock = FakeClock(start)
    val missing =
      Scripted(
        clock,
        PlanRefresh.Login.Missing(PlanStanding.Reason("logged out")),
        used = 1,
        fails = false,
        gate = None
      )
    val _ = PlanRefresh(pools, missing, settings(PlanRefresh.Mode.Auto), clock)
      .standing(PlanPool.ClaudePlan, None, PlanPoolService.Trigger.Pick)
    val held = pools
    assertEquals(held.hold(PlanPool.ClaudePlan, PlanStanding.Held.Held), Right(PlanStanding.Held.Held))
    val holding = Scripted(clock, PlanRefresh.Login.Present, used = 1, fails = false, gate = None)
    val heldView = PlanRefresh(held, holding, settings(PlanRefresh.Mode.Auto), clock)
      .standing(PlanPool.ClaudePlan, None, PlanPoolService.Trigger.Pick)
    val off = Scripted(clock, PlanRefresh.Login.Present, used = 1, fails = false, gate = None)
    val _ = PlanRefresh(pools, off, settings(PlanRefresh.Mode.Off), clock)
      .standing(PlanPool.ClaudePlan, None, PlanPoolService.Trigger.Pick)
    assertEquals((missing.count, holding.count, off.count), (0, 0, 0))
    assert(heldView.exists(blocked))

  test("a plan's own limit blocks the pool until its reset; a reading taken since lifts it"):
    val clock = FakeClock(start)
    val shared = pools
    val reader = Scripted(clock, PlanRefresh.Login.Present, used = 20, fails = false, gate = None)
    val refresh = PlanRefresh(shared, reader, settings(PlanRefresh.Mode.Auto), clock)
    val ref = ModelRef(ModelRef.Provider("claude-code"), ModelRef.Model("sonnet"))
    val reset = ModelClients.Seconds(1_797_775_200L)
    assertEquals(refresh.limited(PlanPool.ClaudePlan, ModelClients.Problem.LimitedUntil(ref, reset)), Right(()))
    assert(refresh.view(PlanPool.ClaudePlan, None).exists(blocked))
    assertEquals(reader.count, 0)
    assertEquals(refresh.limited(PlanPool.ClaudePlan, ModelClients.Problem.Limited(ref, None)), Right(()))
    clock.advance(3_599L)
    assert(refresh.view(PlanPool.ClaudePlan, None).exists(blocked))
    clock.advance(2L)
    assert(refresh.view(PlanPool.ClaudePlan, None).exists(view => !blocked(view)))
    assertEquals(refresh.limited(PlanPool.ClaudePlan, ModelClients.Problem.Limited(ref, None)), Right(()))
    val forced = refresh.refresh(PlanPool.ClaudePlan, PlanPoolService.Trigger.Command, PlanRefresh.Force.Forced)
    assert(forced.exists {
      case PlanRefresh.Outcome.Read(_)                                    => true
      case PlanRefresh.Outcome.Failed(_) | PlanRefresh.Outcome.Skipped(_) => false
    })
    assert(refresh.view(PlanPool.ClaudePlan, None).exists(view => !blocked(view)))

  test("after a step the ChatGPT pool is read, at most once per poll-seconds; the Claude pool is not"):
    val clock = FakeClock(start)
    val reader = Scripted(clock, PlanRefresh.Login.Present, used = 20, fails = false, gate = None)
    val refresh = PlanRefresh(pools, reader, settings(PlanRefresh.Mode.Auto), clock)
    val _ = refresh.stepped(PlanPool.ChatgptPlan)
    val _ = refresh.stepped(PlanPool.ChatgptPlan)
    val _ = refresh.stepped(PlanPool.ClaudePlan)
    assertEquals(reader.count, 1)
    clock.advance(61L)
    val _ = refresh.stepped(PlanPool.ChatgptPlan)
    assertEquals(reader.count, 2)

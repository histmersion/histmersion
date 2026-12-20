package com.histmersion
package domain.automation.models

import domain.kernel.problem.Problems
import plugin.api.{AiFailure, AiRuntime, AiTurn}
import util.database.SharedMemory
import util.nonempty.NonEmptyVector
import util.runtime.{Live, Scope}

import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.concurrent.atomic.{AtomicBoolean, AtomicInteger, AtomicReference}

import scala.util.Random

final class PluginPlanReaderSuite extends FunSuite:
  import PluginPlanReaderSuite.*

  test("law: a plan read from the plugin is stored and read back as the same readings, every field kept"):
    val random = Random(20261220L)
    (1 to 300).foreach { _ =>
      val plan = generated(random)
      val pools = PlanPoolService.InMemory(SharedMemory().cell(PlanPoolService.Pools.none))
      val reader = PluginPlanReader(Scripted(Right(plan)), probe, settings, clock)
      val taken = reader.read(PlanPool.ChatgptPlan).fold(problems => fail(problems.toString), identity)
      assertEquals(pools.record(PlanPool.ChatgptPlan, taken.readings), Right(()))
      val stored = pools.readings(PlanPool.ChatgptPlan).fold(problems => fail(problems.toString), identity)
      assertEquals(PlanReading.newest(stored), taken.readings.sortBy(_.window))
      plan.windows.zip(taken.readings).foreach { (window, reading) =>
        assertEquals(PlanReading.Limit.text(reading.window.limit), window.limit.plain)
        assertEquals(PlanReading.Kind.text(reading.window.kind), window.kind.plain)
        assertEquals(reading.window.model.map(ModelRef.Wire.text(_)), window.model.map(_.plain))
        assertEquals(PlanReading.Percent.value(reading.used), BigDecimal(window.used.plain))
        assertEquals(reading.resetsAt, window.resetsAt.map(seconds => at(seconds.plain)))
        assertEquals(reading.observedAt, Spend.At.now(clock))
        assertEquals(reading.source, PlanReading.Source.AppServer)
      }
      assertEquals(taken.planType, plan.kind.map(kind => PlanStanding.PlanType.lift.carried(kind)))
    }

  test("a refused window with no reset ahead resets after the cool-down; one with its own reset keeps it"):
    val now = Spend.At.now(clock)
    def refused(reset: Option[Long]) = PluginPlanReader.reading(
      window(limit = "claude", kind = "usage_limit", reset = reset, state = AiRuntime.Plan.Window.State.Refused),
      PlanReading.Source.Probe,
      now,
      PlanRefresh.Seconds(3_600L)
    )
    val later = start.plusSeconds(7_200L).getEpochSecond
    assertEquals(refused(None).resetsAt, Some(at(start.plusSeconds(3_600L).getEpochSecond)))
    assertEquals(
      refused(Some(start.minusSeconds(60L).getEpochSecond)).resetsAt,
      Some(at(start.plusSeconds(3_600L).getEpochSecond))
    )
    assertEquals(refused(Some(later)).resetsAt, Some(at(later)))
    assertEquals(refused(None).rejected, PlanReading.Rejected.Rejected)

  test("the runtime's login is asked before a read, at most once per poll interval (master's login cache)"):
    val now = AtomicReference(start)
    val moving = new Clock:
      def getZone: java.time.ZoneId = ZoneOffset.UTC
      override def withZone(zone: java.time.ZoneId): Clock = this
      override def instant: Instant = now.get()
    val source = Scripted(Right(AiRuntime.Plan(Vector.empty, None, None)))
    val reader = PluginPlanReader(source, probe, settings, moving)
    assertEquals(reader.login(PlanPool.ClaudePlan), PlanRefresh.Login.Present)
    assertEquals(reader.login(PlanPool.ClaudePlan), PlanRefresh.Login.Present)
    assertEquals(source.logins, 1)
    now.set(start.plusSeconds(61L))
    assertEquals(reader.login(PlanPool.ClaudePlan), PlanRefresh.Login.Present)
    assertEquals(source.logins, 2)
    assertEquals(reader.login(PlanPool.ChatgptPlan), PlanRefresh.Login.Present)
    assertEquals(source.logins, 3)

  test("a missing login skips the read; an unreadable answer is an unknown login, which still reads"):
    val missing = Scripted(
      Right(AiRuntime.Plan(Vector.empty, None, None)),
      signedIn = Right(AiRuntime.Login.Missing(AiFailure.Reason("not logged in")))
    )
    val pools = PlanPoolService.InMemory(SharedMemory().cell(PlanPoolService.Pools.none))
    val refresh = PlanRefresh(pools, PluginPlanReader(missing, probe, settings, clock), settings, clock)
    assertEquals(
      refresh.refresh(PlanPool.ClaudePlan, PlanPoolService.Trigger.Command, PlanRefresh.Force.Forced),
      Right(PlanRefresh.Outcome.Skipped(PlanRefresh.Skip.NoLogin))
    )
    assertEquals(missing.count, 0)
    val unreadable = Scripted(
      Right(AiRuntime.Plan(Vector.empty, None, None)),
      signedIn = Left(
        NonEmptyVector.one(
          ModelClients.Problem.Failed(
            ModelRef(ModelRef.Provider("claude-code"), ModelRef.Model("haiku")),
            ModelClients.Failure.Unusable(
              ModelClients.Setting("command"),
              ModelClients.Reason("'claude auth status' did not answer JSON: Not logged in")
            )
          )
        )
      )
    )
    val unknown = PluginPlanReader(unreadable, probe, settings, clock)
    assertEquals(
      unknown.login(PlanPool.ClaudePlan),
      PlanRefresh.Login.Unknown(PlanStanding.Reason("'claude auth status' did not answer JSON: Not logged in"))
    )
    val read = PlanRefresh(pools, unknown, settings, clock)
      .refresh(PlanPool.ClaudePlan, PlanPoolService.Trigger.Command, PlanRefresh.Force.Forced)
    assert(read.exists {
      case PlanRefresh.Outcome.Read(_)                                    => true
      case PlanRefresh.Outcome.Failed(_) | PlanRefresh.Outcome.Skipped(_) => false
    })
    assertEquals(unreadable.count, 1)

  test("no runtime plugin to read the plan is a missing login; a registered one is asked"):
    val absent = PluginPlanReader(
      Scripted(Right(AiRuntime.Plan(Vector.empty, None, None)), registered = false),
      probe,
      settings,
      clock
    )
    assert(absent.login(PlanPool.ClaudePlan) match
      case PlanRefresh.Login.Missing(_)                             => true
      case PlanRefresh.Login.Present | PlanRefresh.Login.Unknown(_) => false)
    val present = PluginPlanReader(Scripted(Right(AiRuntime.Plan(Vector.empty, None, None))), probe, settings, clock)
    assertEquals(present.login(PlanPool.ClaudePlan), PlanRefresh.Login.Present)

  test("the probe asks claude-code on the probe model and its time; the ChatGPT read asks codex on the read's time"):
    val source = Scripted(Right(AiRuntime.Plan(Vector.empty, None, None)))
    val reader = PluginPlanReader(source, probe, settings, clock)
    val _ = reader.read(PlanPool.ClaudePlan)
    val _ = reader.read(PlanPool.ChatgptPlan)
    assertEquals(
      source.asked,
      Vector(
        ("claude-code", "haiku", 16, 120L),
        ("codex", "haiku", 16, 10L)
      )
    )

  test("law: the plugin reader feeding PlanRefresh keeps single flight: concurrent picks run one plugin read"):
    val random = Random(7L)
    (1 to 60).foreach { _ =>
      val threads = 2 + random.nextInt(15)
      val gate = AtomicBoolean(false)
      val entered = AtomicInteger(0)
      val source = Scripted(
        Right(
          AiRuntime.Plan(
            Vector(
              window(limit = "claude", kind = "five_hour", reset = None, state = AiRuntime.Plan.Window.State.Allowed)
            ),
            None,
            None
          )
        ),
        gate = Some(gate)
      )
      val pools = PlanPoolService.InMemory(SharedMemory().cell(PlanPoolService.Pools.none))
      val refresh = PlanRefresh(pools, PluginPlanReader(source, probe, settings, clock), settings, clock)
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
      assertEquals(source.count, 1, s"$threads picks")
      assert(views.forall(_.exists(_.standing.windows.nonEmpty)), views.toString)
    }

  test("a failed plugin read is recorded as a failed attempt and reported, with nothing stored"):
    val pools = PlanPoolService.InMemory(SharedMemory().cell(PlanPoolService.Pools.none))
    val failing = Scripted(Left(NonEmptyVector.one(Spending.Problem.Unconfigured)))
    val refresh = PlanRefresh(pools, PluginPlanReader(failing, probe, settings, clock), settings, clock)
    val outcome = refresh.refresh(PlanPool.ClaudePlan, PlanPoolService.Trigger.Command, PlanRefresh.Force.Forced)
    assert(
      outcome.exists {
        case PlanRefresh.Outcome.Failed(_)                                => true
        case PlanRefresh.Outcome.Read(_) | PlanRefresh.Outcome.Skipped(_) => false
      },
      outcome.toString
    )
    assertEquals(pools.readings(PlanPool.ClaudePlan), Right(Vector.empty))

object PluginPlanReaderSuite:
  def start: Instant = Instant.parse("2026-12-20T12:00:00Z")

  def clock: Clock = Clock.fixed(start, ZoneOffset.UTC)

  def at(seconds: Long): Spend.At = Spend.At.of(Instant.ofEpochSecond(seconds))

  def probe: Live[PlanRefresh.Probe] = Live.fixed(
    PlanRefresh.Probe(
      ModelRef.Model("haiku"),
      ToolLoop.MaxTokens(16),
      PlanRefresh.Seconds(120L),
      PlanRefresh.Seconds(10L)
    )
  )

  private def floors =
    PlanFloors.Spec.floors(PlanFloors.Spec("five_hour=25")).fold(_ => throw IllegalStateException("floors"), identity)

  def settings: Live[PlanRefresh.Settings] = Live.fixed(
    PlanRefresh.Settings(
      claude = PlanRefresh.PoolSettings(floors, PlanRefresh.Mode.Auto),
      chatgpt = PlanRefresh.PoolSettings(floors, PlanRefresh.Mode.Auto),
      default = PlanFloors.Floor.of(10),
      margin = PlanFloors.Floor.of(10),
      gap = PlanRefresh.Seconds(600L),
      poll = PlanRefresh.Seconds(60L),
      cooldown = PlanRefresh.Seconds(3_600L)
    )
  )

  def window(
      limit: String,
      kind: String,
      reset: Option[Long],
      state: AiRuntime.Plan.Window.State
  ): AiRuntime.Plan.Window =
    AiRuntime.Plan.Window(
      AiRuntime.Plan.Window.Limit.of(limit),
      AiRuntime.Plan.Window.Kind.of(kind),
      None,
      AiRuntime.Plan.Window.Used(40.0),
      reset.map(AiFailure.EpochSeconds.of),
      state
    )

  def generated(random: Random^): AiRuntime.Plan =
    val kinds = random.shuffle(Vector("300m", "1440m", "10080m")).take(1 + random.nextInt(3))
    val windows = kinds.zipWithIndex.map { (kind, index) =>
      val own = index > 0 && random.nextBoolean()
      AiRuntime.Plan.Window(
        AiRuntime.Plan.Window.Limit.of(if own then s"reserve-$index" else "codex"),
        AiRuntime.Plan.Window.Kind.of(kind),
        Option.when(own)(AiTurn.Request.Model.of(s"gpt-model-$index")),
        AiRuntime.Plan.Window.Used.of((BigDecimal(random.nextInt(12001)) / 100).toDouble),
        Option.when(random.nextBoolean())(
          AiFailure.EpochSeconds.of(start.getEpochSecond + 60L + random.nextInt(900000).toLong)
        ),
        AiRuntime.Plan.Window.State.Allowed
      )
    }
    AiRuntime.Plan(windows, None, Option.when(random.nextBoolean())(AiRuntime.Plan.Kind("plus")))

  final class Scripted(
      answer: Either[Problems, AiRuntime.Plan],
      registered: Boolean = true,
      gate: Option[AtomicBoolean] = None,
      signedIn: Either[Problems, AiRuntime.Login] = Right(AiRuntime.Login.Present(AiFailure.Reason("logged in")))
  ) extends PluginPlanReader.Source:
    private val checks: AtomicInteger = AtomicInteger(0)
    def logins: Int = checks.get()

    def login(ref: ModelRef, request: AiRuntime.Login.Request): Either[Problems, AiRuntime.Login] =
      val _ = checks.incrementAndGet()
      signedIn

    private val counted: AtomicInteger = AtomicInteger(0)
    private val seen: AtomicReference[Vector[(String, String, Int, Long)]] = AtomicReference(Vector.empty)
    def count: Int = counted.get()
    def asked: Vector[(String, String, Int, Long)] = seen.get()

    def reads(provider: ModelRef.Provider): Boolean = registered

    def plan(ref: ModelRef, request: AiRuntime.Plan.Request): Either[Problems, AiRuntime.Plan] =
      val _ = counted.incrementAndGet()
      val _ = seen.updateAndGet(
        _ :+ (
          ModelRef.Wire.text(ref.provider),
          request.model.plain,
          request.maxTokens.plain,
          request.timeout.plain
        )
      )
      gate.foreach(open => while !open.get() do ())
      answer

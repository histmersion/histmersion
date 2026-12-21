package com.histmersion
package domain.automation.models

import api.automation.models.{QuotaGuardInfo, QuotaInfo}
import domain.automation.agents.{AgentDefinition, RunToken, RunTokens}
import domain.automation.subjects.AgentRun
import domain.kernel.principal.Principal
import kernel.Newtype
import operations.grant.{Authorizer, Grant}
import operations.registry.Gated
import util.database.SharedMemory
import util.runtime.Live

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}
import java.util.{HexFormat, SplittableRandom}

final class QuotaGuardControllersSuite extends FunSuite:
  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC)
  private def step: AgentRun.Step = AgentRun.Step(AgentRun.Id("run"), AgentRun.Step.Name("model"))
  private def settings: PlanRefresh.Settings =
    val floors = PlanFloors.Spec.floors(PlanFloors.Spec("five_hour=25")).getOrElse(fail("floors"))
    PlanRefresh.Settings(
      claude = PlanRefresh.PoolSettings(floors, PlanRefresh.Mode.Auto),
      chatgpt = PlanRefresh.PoolSettings(floors, PlanRefresh.Mode.Auto),
      default = PlanFloors.Floor.of(10),
      margin = PlanFloors.Floor.of(10),
      gap = PlanRefresh.Seconds(600L),
      poll = PlanRefresh.Seconds(60L),
      cooldown = PlanRefresh.Seconds(3600L)
    )

  private object Text extends Newtype[String, Pure]:
    def authorization: Gated.Authorization =
      val random = SplittableRandom(7L)
      Gated.Authorization.lift.carried(
        carry("Bearer hmrt_" + Vector.fill(4)(HexFormat.of().toHexDigits(random.nextLong())).mkString)
      )

  final private class Fixture(grants: Set[Grant.Name]):
    val memory = SharedMemory()
    val pools = PlanPoolService.InMemory(memory.cell(PlanPoolService.Pools.none))
    val tokens = RunTokens(clock, SplittableRandom(7L), memory.cell(Vector.empty))
    val authorizer = Authorizer(new Authorizer.Policy:
      def permits(principal: Principal): Set[Grant.Name] = grants)
    val controller: QuotaGuardControllers^ =
      QuotaGuardControllers(tokens, pools, Live.fixed(settings), memory, authorizer, clock)
    def issued(): Unit =
      val _ =
        tokens.issued(AgentDefinition.ArticleFixer.name, step, Set.empty, RunToken.Lifetime.of(Duration.ofSeconds(60)))

  private def report(used: Int): QuotaGuardInfo = QuotaGuardInfo(
    QuotaGuardInfo.Source("mod"),
    Vector(
      QuotaGuardInfo.Window(
        QuotaInfo.Kind("five_hour"),
        QuotaInfo.Percent.lift.carried(PlanReading.Percent.of(BigDecimal(used))),
        None
      )
    )
  )

  test("a run token reports its windows without human credentials and stops at the plan's floor"):
    val fixture = Fixture(Set.empty)
    fixture.issued()
    val allowed =
      fixture.controller.answer(report(50), Some(Text.authorization), fail("a run token asked for human credentials"))
    assertEquals(allowed.map(_.allow), Right(QuotaGuardInfo.Allow.yes))
    val stopped =
      fixture.controller.answer(report(95), Some(Text.authorization), fail("a run token asked for human credentials"))
    assertEquals(stopped.map(_.allow), Right(QuotaGuardInfo.Allow.no))
    assert(stopped.toOption.flatMap(_.reason).isDefined)
    assertEquals(
      fixture.pools.readings(PlanPool.ClaudePlan).map(_.map(_.source)),
      Right(Vector(PlanReading.Source.Mod))
    )

  test("a revoked token cannot record a quota reading"):
    val fixture = Fixture(Set.empty)
    fixture.issued()
    fixture.tokens.revoked(step)
    assert(fixture.controller.answer(report(95), Some(Text.authorization), Right(Principal.Local)).isLeft)
    assertEquals(fixture.pools.readings(PlanPool.ClaudePlan), Right(Vector.empty))

  test("an interactive report requires settings-write and a read-only caller changes nothing"):
    val refused = Fixture(Set(Grant.SettingsRead.name))
    assert(refused.controller.answer(report(50), None, Right(Principal.Local)).isLeft)
    assertEquals(refused.pools.readings(PlanPool.ClaudePlan), Right(Vector.empty))
    val allowed = Fixture(Set(Grant.SettingsWrite.name))
    assertEquals(
      allowed.controller.answer(report(50), None, Right(Principal.Local)).map(_.allow),
      Right(QuotaGuardInfo.Allow.yes)
    )

  test("a held pool stops a reporting session even with no new windows"):
    val fixture = Fixture(Set(Grant.SettingsWrite.name))
    assert(fixture.pools.hold(PlanPool.ClaudePlan, PlanStanding.Held.Held).isRight)
    assertEquals(
      fixture.controller
        .answer(QuotaGuardInfo(QuotaGuardInfo.Source("interactive"), Vector.empty), None, Right(Principal.Local))
        .map(_.allow),
      Right(QuotaGuardInfo.Allow.no)
    )

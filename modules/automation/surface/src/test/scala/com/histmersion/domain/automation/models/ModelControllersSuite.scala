package com.histmersion
package domain.automation.models

import api.automation.models.{ModelsInfo, QuotaInfo}
import api.kernel.contribution.PluginStanding
import domain.automation.agents.AgentRole
import domain.automation.scheduler.Pass
import domain.automation.workflows.WorkflowDefinition
import domain.kernel.contribution.PluginContribution
import domain.kernel.problem.Problems
import kernel.boundary.text.Show.shown
import util.database.SharedMemory
import util.nonempty.NonEmptyVector
import util.runtime.Live

import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}

final class ModelControllersSuite extends FunSuite:
  private val clock = Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC)

  private def price(input: Int, output: Int): Price =
    Price(
      input = Price.Rate.of(BigDecimal(input)),
      output = Price.Rate.of(BigDecimal(output)),
      cacheRead = None,
      cacheWrite = None
    )

  private val defaults = ModelSettings.Defaults(
    chains = Map(AgentRole.Extractor -> Chain.Spec.chain(Chain.Spec("claude-code:sonnet > local:qwen"))),
    fallthrough = Set.empty,
    allowances = Right(Vector.empty),
    prices = Right(Map(ModelRef.Model("qwen") -> price(input = 0, output = 0)))
  )

  private val budgets = Budgets(
    dailyUsd = Budgets.Usd.of(BigDecimal(10)),
    monthlyUsd = Budgets.Usd.of(BigDecimal(150)),
    run = Budgets.PerRun(Budgets.Usd.of(BigDecimal(2)), Usage.Tokens.of(400_000L)),
    cacheRead = ReservingClient.Weight.of(BigDecimal("0.1")),
    overhead = Usage.Tokens.of(1024L)
  )

  private val floors = PlanFloors.Spec.floors(PlanFloors.Spec("five_hour=25")).getOrElse(fail("floors"))

  private val plans = PlanRefresh.Settings(
    claude = PlanRefresh.PoolSettings(floors, PlanRefresh.Mode.Auto),
    chatgpt = PlanRefresh.PoolSettings(floors, PlanRefresh.Mode.Auto),
    default = PlanFloors.Floor.of(10),
    margin = PlanFloors.Floor.of(10),
    gap = PlanRefresh.Seconds(600L),
    poll = PlanRefresh.Seconds(60L),
    cooldown = PlanRefresh.Seconds(3_600L)
  )

  final private class Ready extends ModelClients:
    def client(model: ModelRef): Either[Problems, ModelClient] = Right(new ModelClient:
      def ref: ModelRef = model
      def features: Set[ModelClient.Feature] = Set.empty
      def turn(request: ModelTurn.Request): Either[Problems, ModelTurn] =
        Left(NonEmptyVector.one(Spending.Problem.Unconfigured)))
    def providers: Either[Problems, Vector[ModelClients.Provider]] = Right(Vector.empty)
    def models(provider: ModelRef.Provider): Either[Problems, Vector[ModelRef]] = Right(Vector.empty)
    def doctor(ref: ModelRef, reach: ModelClients.Reach): Either[Problems, ModelClients.Doctor] =
      Right(ModelClients.Doctor(ref, Vector.empty, Vector.empty))

  private def controllers: ModelControllers = controllers(ModelCooldownService.InMemory(SharedMemory().cell(Map.empty)))

  private def controllers(cooldowns: ModelCooldownService): ModelControllers =
    controllers(cooldowns, Admissions.of(Vector.empty, Vector.empty))

  private def controllers(cooldowns: ModelCooldownService, admissions: Admissions): ModelControllers =
    val saved = ModelSettingsService.InMemory(SharedMemory().cell(ModelSettings.none))
    val pools = PlanPoolService.InMemory(SharedMemory().cell(PlanPoolService.Pools.none))
    val spending = new ReservingClients.Settings:
      def spending: Either[Problems, Spending] =
        saved.saved.flatMap(settings => Spending.of(budgets, PlanPool.Logins.plans, settings, defaults))
    val refresh = PlanRefresh(pools, PlanRefresh.Reader.none, Live.fixed(plans), clock)
    val picker = ModelPicker(Ready(), spending, admissions, refresh, cooldowns, clock)
    ModelControllers(
      saved,
      Live.fixed(defaults),
      picker,
      pools,
      refresh,
      Live.fixed(plans),
      clock,
      installedButGone,
      ModelControllers.Engine(
        Vector(WorkflowDefinition.Id("review-article"), WorkflowDefinition.Id("enrich-source")),
        Some(Pass.Places(3))
      )
    )

  private def installedButGone: PluginContribution.Directory = contribution =>
    if contribution.id == PluginContribution.Id("zq-gone") then PluginContribution.Standing.NotInstalled
    else PluginContribution.Standing.Installed(PluginContribution.Plugin("ai-fixture"))

  private def role(info: ModelsInfo, name: ModelsInfo.Role): ModelsInfo.RoleChain =
    info.roles.find(_.role == name).getOrElse(fail("role"))

  test("models: config's chain with each model's standing and the model a run would use, no reading taken"):
    val shown = controllers.models.fold(problems => fail(problems.toString), identity)
    val extractor = role(shown, ModelsInfo.Role("extractor"))
    assertEquals(extractor.source, ModelsInfo.Source.Config)
    assertEquals(
      extractor.models.map(_.model),
      Vector(ModelsInfo.Model("claude-code:sonnet"), ModelsInfo.Model("local:qwen"))
    )
    assertEquals(extractor.active, Some(ModelsInfo.Model("claude-code:sonnet")))
    assertEquals(extractor.fallthrough, ModelsInfo.Fallthrough.Refused)

  test("models: the engine's pipelines in name order and its runs at once, as master's models read listed them"):
    val shown = controllers.models.fold(problems => fail(problems.toString), identity)
    assertEquals(shown.pipelines, Vector(ModelsInfo.Pipeline("enrich-source"), ModelsInfo.Pipeline("review-article")))
    assertEquals(shown.maxConcurrentRuns, Some(ModelsInfo.Runs(3)))
    assert(
      ModelsInfo.markdown(shown).shown.startsWith("pipelines: enrich-source, review-article; at most 3 runs at once"),
      ModelsInfo.markdown(shown).shown
    )

  test("quota lists the metered allowances beside the plan pools, the same ones the models read shows"):
    val models = controllers
    val shown = models.models.fold(problems => fail(problems.toString), identity)
    val quota = models.quota.fold(problems => fail(problems.toString), identity)
    assertEquals(quota.metered, shown.allowances)
    assert(ModelsInfo.markdown(shown).shown.nonEmpty)
    assert(QuotaInfo.markdown(quota).shown.contains("### Metered allowances"), QuotaInfo.markdown(quota).shown)

  test("quota lists the models resting after a reported limit until when, as master's quota read did; ended ones go"):
    val now = Spend.At.now(clock)
    val qwen = ModelRef(ModelRef.Provider("local"), ModelRef.Model("qwen"))
    val resting = ModelCooldown(model = qwen, until = Spend.At.later(now, 1_800L), since = Spend.At.later(now, -60L))
    val ended = ModelCooldown(
      model = ModelRef(ModelRef.Provider("local"), ModelRef.Model("llama")),
      until = Spend.At.later(now, -1L),
      since = Spend.At.later(now, -3_600L)
    )
    val cooldowns = ModelCooldownService.InMemory(SharedMemory().cell(Map.empty))
    assertEquals(cooldowns.cool(resting), Right(()))
    assertEquals(cooldowns.cool(ended), Right(()))
    val models = controllers(cooldowns)
    val quota = models.quota.fold(problems => fail(problems.toString), identity)
    assertEquals(
      quota.cooldowns,
      Vector(
        QuotaInfo.Cooldown(
          ModelsInfo.Model("local:qwen"),
          ModelsInfo.At.lift.carried(resting.until),
          ModelsInfo.Why("it reported its usage limit")
        )
      )
    )
    val markdown = QuotaInfo.markdown(quota).shown
    assert(markdown.contains("### Cooling down"), markdown)
    assert(
      markdown.contains("- `local:qwen` — it reported its usage limit; skipped until 2026-12-20T12:30:00Z"),
      markdown
    )
    val extractor =
      role(models.models.fold(problems => fail(problems.toString), identity), ModelsInfo.Role("extractor"))
    val qwenEntry = extractor.models.find(_.model == ModelsInfo.Model("local:qwen")).getOrElse(fail("qwen"))
    assertEquals(qwenEntry.standing, ModelsInfo.Standing.Exhausted)
    assertEquals(qwenEntry.freesAt, Some(ModelsInfo.At.lift.carried(resting.until)))
    assert(
      !QuotaInfo
        .markdown(controllers.quota.fold(problems => fail(problems.toString), identity))
        .shown
        .contains("Cooling down")
    )

  test("a chain saved over config decides, reset goes back, and an unreadable model or role is refused"):
    val models = controllers
    val saved = models
      .setChain(ModelsInfo.Role("extractor"), ModelsInfo.ChainSet(Vector(ModelsInfo.Model("local:qwen"))))
      .fold(problems => fail(problems.toString), identity)
    assertEquals((saved.source, saved.active), (ModelsInfo.Source.Saved, Some(ModelsInfo.Model("local:qwen"))))
    val reset = models.resetChain(ModelsInfo.Role("extractor")).fold(problems => fail(problems.toString), identity)
    assertEquals(reset.source, ModelsInfo.Source.Config)
    assert(
      models.setChain(ModelsInfo.Role("extractor"), ModelsInfo.ChainSet(Vector(ModelsInfo.Model("nocolon")))).isLeft
    )
    assert(models.setChain(ModelsInfo.Role("nobody"), ModelsInfo.ChainSet(Vector.empty)).isLeft)

  test("a chained model whose provider is not installed stays in the chain as written and says so"):
    val models = controllers
    val saved = models
      .setChain(
        ModelsInfo.Role("extractor"),
        ModelsInfo.ChainSet(Vector(ModelsInfo.Model("zq-gone:m"), ModelsInfo.Model("local:qwen")))
      )
      .fold(problems => fail(problems.toString), identity)
    assertEquals(saved.models.map(_.model), Vector(ModelsInfo.Model("zq-gone:m"), ModelsInfo.Model("local:qwen")))
    assertEquals(
      saved.models.map(_.plugin),
      Vector(PluginStanding.NotInstalled, PluginStanding.Installed(PluginStanding.Plugin("ai-fixture")))
    )
    assertEquals(saved.active, Some(ModelsInfo.Model("local:qwen")))
    assert(
      ModelsInfo.RoleChain.markdown(saved).shown.contains("`zq-gone:m`"),
      ModelsInfo.RoleChain.markdown(saved).shown
    )
    assert(ModelsInfo.RoleChain.markdown(saved).shown.contains("provider (not installed)"))

  test("an allowance is saved over config and dropped; bad limits are refused with nothing saved"):
    val models = controllers
    val saved = models
      .setAllowance(
        ModelsInfo.AllowanceSet(
          ModelsInfo.Target("local:*"),
          Vector(ModelsInfo.Limit("500k tokens/5h"), ModelsInfo.Limit("5 usd/day")),
          Some(ModelsInfo.Reserve(20))
        )
      )
      .fold(problems => fail(problems.toString), identity)
    assertEquals(saved.limits.length, 2)
    assertEquals(saved.reservePct, ModelsInfo.Reserve(20))
    assert(
      models
        .setAllowance(ModelsInfo.AllowanceSet(ModelsInfo.Target("local:*"), Vector(ModelsInfo.Limit("lots")), None))
        .isLeft
    )
    assertEquals(
      models.removeAllowance(ModelsInfo.Target("local:*")).map(_.reset),
      Right(ModelsInfo.Reset.Removed)
    )
    assertEquals(
      models.removeAllowance(ModelsInfo.Target("local:*")).map(_.reset),
      Right(ModelsInfo.Reset.Unchanged)
    )

  test("models: each allowance shows every limit's use — used, left, reserve, usable — and when a spent one frees"):
    val now = Spend.At.now(clock)
    val hourly = Limit.Spec.limit(Limit.Spec("1000 tokens/1h")).getOrElse(fail("limit"))
    val daily = Limit.Spec.limit(Limit.Spec("5 usd/day")).getOrElse(fail("limit"))
    val local = Allowance.Target.Provider(ModelRef.Provider("local"))
    val spentAt = Spend.At.later(now, -600L)
    val models = controllers(
      ModelCooldownService.InMemory(SharedMemory().cell(Map.empty)),
      Admissions.of(
        Vector.empty,
        Vector(Admissions.Entry(Spending.limitKey(local, hourly), spentAt, Admissions.Units.counted(BigInt(900))))
      )
    )
    val _ = models
      .setAllowance(
        ModelsInfo.AllowanceSet(
          ModelsInfo.Target("local:*"),
          Vector(ModelsInfo.Limit("1000 tokens/1h"), ModelsInfo.Limit("5 usd/day")),
          Some(ModelsInfo.Reserve(20))
        )
      )
      .fold(problems => fail(problems.toString), identity)
    val shown = models.models.fold(problems => fail(problems.toString), identity)
    val allowance = shown.allowances.find(_.target == ModelsInfo.Target("local:*")).getOrElse(fail("no allowance"))
    def amount(text: String): ModelsInfo.Amount = ModelsInfo.Amount.lift.carried(Limit.Amount.of(BigDecimal(text)))
    val freed = ModelsInfo.At.lift.carried(Spend.At.later(spentAt, 3_600L))
    assertEquals(
      allowance.usage,
      Vector(
        ModelsInfo.LimitUse(
          ModelWording.limit(hourly),
          used = amount("900"),
          remaining = amount("100"),
          reserve = amount("200"),
          usable = ModelsInfo.Usability.Unusable,
          freesAt = Some(freed)
        ),
        ModelsInfo.LimitUse(
          ModelWording.limit(daily),
          used = amount("0"),
          remaining = amount("5"),
          reserve = amount("1"),
          usable = ModelsInfo.Usability.Usable,
          freesAt = None
        )
      )
    )
    assertEquals(allowance.usable, Some(ModelsInfo.Usability.Unusable))
    assertEquals(allowance.freesAt, Some(freed))
    val text = ModelsInfo.markdown(shown).shown
    assert(text.contains(s"below its reserve until ${freed.shown}"), text)
    assert(text.contains(s"900 used, 100 left, reserve 200 — spent until ${freed.shown}"), text)
    assert(text.contains("0 used, 5 left, reserve 1"), text)

  test("quota: the hold blocks a pool and is released; floors saved over config and dropped; fallthrough per role"):
    val models = controllers
    val held = models
      .setPool(
        QuotaInfo.Pool("claude-plan"),
        QuotaInfo.PoolSet(Some(QuotaInfo.Held.Held), Some(QuotaInfo.Floors("five_hour=30")))
      )
      .fold(problems => fail(problems.toString), identity)
    assertEquals((held.held, held.usable), (QuotaInfo.Held.Held, QuotaInfo.Usable.Blocked))
    assertEquals((held.floors, held.floorsSource), (QuotaInfo.Floors("five_hour=30"), ModelsInfo.Source.Saved))
    val released = models
      .setPool(QuotaInfo.Pool("claude-plan"), QuotaInfo.PoolSet(Some(QuotaInfo.Held.Free), Some(QuotaInfo.Floors(""))))
      .fold(problems => fail(problems.toString), identity)
    assertEquals((released.held, released.floorsSource), (QuotaInfo.Held.Free, ModelsInfo.Source.Config))
    assert(models.setPool(QuotaInfo.Pool("nope"), QuotaInfo.PoolSet(None, None)).isLeft)
    val through = models
      .setFallthrough(ModelsInfo.Role("reviewer"), QuotaInfo.FallthroughSet(ModelsInfo.Fallthrough.Allowed))
      .fold(problems => fail(problems.toString), identity)
    assert(
      through.fallthrough.exists(each =>
        each.role == ModelsInfo.Role("reviewer") && each.fallthrough == ModelsInfo.Fallthrough.Allowed &&
          each.source == ModelsInfo.Source.Saved
      )
    )

  test("refresh: with no runtime that reads a plan, each pool's attempt is recorded as failed and counted"):
    val models = controllers
    val refreshed = models.refreshed(QuotaInfo.Refresh(None)).fold(problems => fail(problems.toString), identity)
    assertEquals(refreshed.map(_.pool), Vector(QuotaInfo.Pool("claude-plan"), QuotaInfo.Pool("chatgpt-plan")))
    val quota = models.quota.fold(problems => fail(problems.toString), identity)
    assertEquals(quota.plans.map(_.refreshesToday), Vector(QuotaInfo.Count(1), QuotaInfo.Count(1)))

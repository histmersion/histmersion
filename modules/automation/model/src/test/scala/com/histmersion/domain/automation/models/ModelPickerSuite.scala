package com.histmersion
package domain.automation.models

import domain.automation.agents.{AgentRole, RunOptions, RunSelection, RunService, RunState, RunSteps}
import domain.kernel.creator.Creator
import domain.kernel.entity.IdSource
import domain.kernel.problem.Problems
import util.database.SharedMemory
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import java.time.{Clock, Duration, Instant, ZoneOffset}

final class ModelPickerSuite extends FunSuite:
  private val clock = Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC)
  private val now = Spend.At.now(clock)

  private def ref(wire: String): ModelRef =
    ModelRef.Wire.parsed(ModelRef.Wire.lift.carried(Misread.Text.of(wire))).getOrElse(fail(wire))

  private val plan = ref("claude-code:sonnet")
  private val paidKey = ref("anthropic:sonnet")
  private val local = ref("local:qwen")
  private val unpriced = ref("openai:unpriced")

  private def price(input: Int, output: Int): Price =
    Price(
      input = Price.Rate.of(BigDecimal(input)),
      output = Price.Rate.of(BigDecimal(output)),
      cacheRead = None,
      cacheWrite = None
    )

  private def spending(dailyUsd: BigDecimal): Spending =
    Spending(
      Budgets(
        dailyUsd = Budgets.Usd.of(dailyUsd),
        monthlyUsd = Budgets.Usd.of(BigDecimal(150)),
        run = Budgets.PerRun(Budgets.Usd.of(BigDecimal(2)), Usage.Tokens.of(400_000L)),
        cacheRead = ReservingClient.Weight.of(BigDecimal("0.1")),
        overhead = Usage.Tokens.of(1024L)
      ),
      Vector.empty,
      Vector.empty,
      Map(
        ModelRef.Model("sonnet") -> price(input = 3, output = 15),
        ModelRef.Model("qwen") -> price(input = 0, output = 0)
      ),
      PlanPool.Logins.plans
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

  final private class Unread extends PlanRefresh.Reader:
    def login(pool: PlanPool): PlanRefresh.Login = PlanRefresh.Login.Present
    def read(pool: PlanPool): Either[Problems, PlanRefresh.Taken] = Left(
      NonEmptyVector.one(Spending.Problem.Unconfigured)
    )

  private val floors = PlanFloors.Spec.floors(PlanFloors.Spec("five_hour=25")).getOrElse(fail("floors"))

  private val refreshSettings = PlanRefresh.Settings(
    claude = PlanRefresh.PoolSettings(floors, PlanRefresh.Mode.Auto),
    chatgpt = PlanRefresh.PoolSettings(floors, PlanRefresh.Mode.Auto),
    default = PlanFloors.Floor.of(10),
    margin = PlanFloors.Floor.of(10),
    gap = PlanRefresh.Seconds(600L),
    poll = PlanRefresh.Seconds(60L),
    cooldown = PlanRefresh.Seconds(3_600L)
  )

  private def used(percent: Int): PlanReading =
    PlanReading(
      window = PlanReading.Window(PlanReading.Limit("claude"), PlanReading.Kind("five_hour"), None),
      used = PlanReading.Percent.of(BigDecimal(percent)),
      resetsAt = Some(Spend.At.later(now, 3_600L)),
      rejected = PlanReading.Rejected.Accepted,
      observedAt = now,
      source = PlanReading.Source.Mod
    )

  private def picker(spent: Spending, pools: PlanPoolService, admissions: Admissions): ModelPicker =
    picker(spent, pools, admissions, rested, clock)

  private def picker(
      spent: Spending,
      pools: PlanPoolService,
      admissions: Admissions,
      cooldowns: ModelCooldownService,
      at: Clock
  ): ModelPicker =
    val settings = new ReservingClients.Settings:
      def spending: Either[Problems, Spending] = Right(spent)
    ModelPicker(
      Ready(),
      settings,
      admissions,
      PlanRefresh(pools, Unread(), Live.fixed(refreshSettings), at),
      cooldowns,
      at
    )

  private def rested: ModelCooldownService = ModelCooldownService.InMemory(SharedMemory().cell(Map.empty))

  private def restingSince(model: ModelRef, until: Spend.At): ModelCooldown =
    ModelCooldown(model = model, until = until, since = now)

  private def later(seconds: Long): Clock = Clock.offset(clock, Duration.ofSeconds(seconds))

  private def chain(models: ModelRef*): Chain = Chain.of(models.toVector).getOrElse(fail("chain"))

  private def fresh: PlanPoolService = PlanPoolService.InMemory(SharedMemory().cell(PlanPoolService.Pools.none))

  private def below: PlanPoolService =
    val pools = fresh
    assertEquals(pools.record(PlanPool.ClaudePlan, Vector(used(90))), Right(()))
    pools

  private def chosen(picked: Either[Problems, ModelPicker.Picked]): Chain.Choice =
    picked.fold(problems => fail(problems.toString), _.choice)

  test("a plan with no reading and no price is ready and picked: it claims no budget"):
    val choice = chosen(
      picker(spending(BigDecimal(10)), fresh, Admissions.of(Vector.empty, Vector.empty))
        .pick(chain(plan, paidKey), Chain.Fallthrough.Refused)
    )
    assertEquals(choice, Chain.Choice.Picked(plan, Vector.empty))

  test("a usable first model prevents later client construction and plan login or refresh"):
    val clients = new ModelClients:
      def client(model: ModelRef): Either[Problems, ModelClient] =
        assertEquals(model, local)
        Ready().client(model)
      def providers: Either[Problems, Vector[ModelClients.Provider]] = Right(Vector.empty)
      def models(provider: ModelRef.Provider): Either[Problems, Vector[ModelRef]] = Right(Vector.empty)
      def doctor(ref: ModelRef, reach: ModelClients.Reach): Either[Problems, ModelClients.Doctor] =
        throw AssertionError("picking must not run doctor")
    val reader = new PlanRefresh.Reader:
      def login(pool: PlanPool): PlanRefresh.Login = throw AssertionError("a later plan must not be inspected")
      def read(pool: PlanPool): Either[Problems, PlanRefresh.Taken] =
        throw AssertionError("a later plan must not refresh")
    val settings = new ReservingClients.Settings:
      def spending: Either[Problems, Spending] = Right(ModelPickerSuite.this.spending(BigDecimal(10)))
    val picked = ModelPicker(
      clients,
      settings,
      Admissions.of(Vector.empty, Vector.empty),
      PlanRefresh(fresh, reader, Live.fixed(refreshSettings), clock),
      rested,
      clock
    ).pick(chain(local, plan, paidKey), Chain.Fallthrough.Refused).fold(problems => fail(problems.toString), identity)
    assertEquals(picked.choice, Chain.Choice.Picked(local, Vector.empty))
    assertEquals(picked.standings, Vector(local -> Chain.Standing.Usable))

  test("a plan below its floor never falls through to the paid key without the role's consent"):
    val choice = chosen(
      picker(spending(BigDecimal(10)), below, Admissions.of(Vector.empty, Vector.empty))
        .pick(chain(plan, paidKey), Chain.Fallthrough.Refused)
    )
    choice match
      case Chain.Choice.Exhausted(passed, frees, _, plan) =>
        assertEquals(plan, Chain.PlanBlocked.Blocked)
        assertEquals(passed.map(_.model), Vector(this.plan, paidKey))
        assertEquals(passed.map(_.why).collect { case Chain.Why.PlanOnly => () }.length, 1)
        assertEquals(frees.map(_.at), Some(Spend.At.later(now, 3_600L)))
      case Chain.Choice.Picked(_, _) | Chain.Choice.Unusable(_) => fail(choice.toString)

  test("with fallthrough on for the role the chain falls to the paid key; a free local model never needs it"):
    val pick = picker(spending(BigDecimal(10)), below, Admissions.of(Vector.empty, Vector.empty))
    assert(chosen(pick.pick(chain(plan, paidKey), Chain.Fallthrough.Allowed)) match
      case Chain.Choice.Picked(model, _)                                 => model == paidKey
      case Chain.Choice.Exhausted(_, _, _, _) | Chain.Choice.Unusable(_) => false)
    assert(chosen(pick.pick(chain(plan, local), Chain.Fallthrough.Refused)) match
      case Chain.Choice.Picked(model, _)                                 => model == local
      case Chain.Choice.Exhausted(_, _, _, _) | Chain.Choice.Unusable(_) => false)

  test("a held pool is named among the held; an unpriced metered model is passed as unready"):
    val pools = fresh
    assertEquals(pools.hold(PlanPool.ClaudePlan, PlanStanding.Held.Held), Right(PlanStanding.Held.Held))
    val choice = chosen(
      picker(spending(BigDecimal(10)), pools, Admissions.of(Vector.empty, Vector.empty))
        .pick(chain(unpriced, plan), Chain.Fallthrough.Refused)
    )
    choice match
      case Chain.Choice.Exhausted(passed, _, held, _) =>
        assertEquals(held, Vector(PlanPool.ClaudePlan.pool))
        assert(
          passed.exists(each =>
            each.model == unpriced && (each.why match
              case Chain.Why.Unready(_)                                                   => true
              case Chain.Why.Unavailable(_) | Chain.Why.Exhausted(_) | Chain.Why.PlanOnly => false)
          )
        )
      case Chain.Choice.Picked(_, _) | Chain.Choice.Unusable(_) => fail(choice.toString)

  test("ingest preflight reads live saved chains and refuses paid fallback without role consent"):
    val memory = SharedMemory()
    val saved = ModelSettingsService.InMemory(memory.cell(ModelSettings.none))
    val defaults = ModelSettings.Defaults(
      Map(AgentRole.Extractor -> Right(chain(plan, paidKey))),
      Set.empty,
      Right(Vector.empty),
      Right(Map.empty)
    )
    val options = new RunOptions.Reader:
      def read(document: RunJobs.Document): Either[Problems, RunOptions] =
        fail("preflight must not parse a run or call a model")
    val pools = below
    val selection = RunSelection(
      saved,
      Live.fixed(defaults),
      picker(spending(BigDecimal(10)), pools, Admissions.of(Vector.empty, Vector.empty)),
      options
    )
    assert(selection.forRole(AgentRole.Extractor).isLeft)
    assertEquals(saved.chainSet(AgentRole.Extractor, chain(plan, local)), Right(chain(plan, local)))
    assertEquals(selection.forRole(AgentRole.Extractor), Right(local))
    assertEquals(saved.chainReset(AgentRole.Extractor), Right(ModelSettings.Reset.Removed))
    assertEquals(saved.fallthroughSet(AgentRole.Extractor, Chain.Fallthrough.Allowed), Right(Chain.Fallthrough.Allowed))
    assertEquals(selection.forRole(AgentRole.Extractor), Right(paidKey))
    assert(selection.forRole(AgentRole.Reviewer).isLeft)

  test("run-wide and role overrides retain chains and precede the live saved or default role chain"):
    val memory = SharedMemory()
    val saved = ModelSettingsService.InMemory(memory.cell(ModelSettings.none))
    val defaults = ModelSettings.Defaults(
      Map(AgentRole.Extractor -> Right(chain(paidKey))),
      Set.empty,
      Right(Vector.empty),
      Right(Map.empty)
    )
    def selection(overrides: Vector[RunOptions.Model]): RunSelection =
      val options = new RunOptions.Reader:
        def read(document: RunJobs.Document): Either[Problems, RunOptions] = Right(
          RunOptions(
            fix = None,
            rounds = None,
            title = None,
            kind = None,
            query = None,
            topics = None,
            tags = None,
            modelFor = overrides,
            notes = Vector.empty,
            chainReview = None,
            minSources = None,
            maxArticles = None,
            autoIngest = None,
            hint = None,
            subGoals = None,
            oaBacklog = None
          )
        )
      RunSelection(
        saved,
        Live.fixed(defaults),
        picker(spending(BigDecimal(10)), below, Admissions.of(Vector.empty, Vector.empty)),
        options
      )
    val at = RunJobs.Stamp.now(clock)
    val record = RunService.Record(
      RunJobs.Row(
        IdSource.counting(clock.instant()).next[RunJobs.Row](),
        RunJobs.Status.lift.carried(RunState.Queued.wire),
        RunJobs.Pipeline("enrich-source"),
        RunJobs.Target("zqsource2000_evidence"),
        RunJobs.Document("{}"),
        RunJobs.Dry.No,
        Creator.unrecorded,
        created = at,
        updated = at
      ),
      RunState.Queued
    )
    val global = record.modify(_.row.specification.model).setTo(Some(RunJobs.Model("claude-code:sonnet > local:qwen")))
    assertEquals(selection(Vector.empty).forRun(global, AgentRole.Extractor).map(_.model), Right(local))
    val overridden = record.modify(_.row.specification.model).setTo(Some(RunJobs.Model("anthropic:sonnet")))
    assertEquals(
      selection(Vector(RunOptions.Model(AgentRole.Extractor, chain(plan, local))))
        .forRun(overridden, AgentRole.Extractor)
        .map(_.model),
      Right(local)
    )
    assertEquals(selection(Vector.empty).forRun(record, AgentRole.Extractor).map(_.model), Right(paidKey))
    val blocked = record.modify(_.row.specification.model).setTo(Some(RunJobs.Model("claude-code:sonnet")))
    selection(Vector.empty).forRun(blocked, AgentRole.Extractor) match
      case Left(RunSteps.Halt.Pause(_, until)) =>
        assertEquals(until, Some(RunJobs.Stamp.lift.carried(Spend.At.later(now, 3600L))))
      case other => fail(other.toString)

  test("a metered model whose day cap is spent is exhausted until the next UTC midnight"):
    val spent = spending(BigDecimal("0.5"))
    val admissions = Admissions.of(
      spent.caps,
      Vector(
        Admissions.Entry(Spending.daily, Spend.At.later(now, -60L), Admissions.Units.usd(Price.Usd.of(BigDecimal(1))))
      )
    )
    val choice = chosen(picker(spent, fresh, admissions).pick(chain(paidKey), Chain.Fallthrough.Refused))
    choice match
      case Chain.Choice.Exhausted(_, frees, _, plan) =>
        assertEquals(plan, Chain.PlanBlocked.Clear)
        assertEquals(
          frees.map(_.at),
          Some(Spend.At.now(Clock.fixed(Instant.parse("2026-12-21T00:00:00Z"), ZoneOffset.UTC)))
        )
      case Chain.Choice.Picked(_, _) | Chain.Choice.Unusable(_) => fail(choice.toString)

  test("a start refuses a role with no chain or no usable model, and admits one whose budget is spent"):
    val memory = SharedMemory()
    val saved = ModelSettingsService.InMemory(memory.cell(ModelSettings.none))
    val defaults = ModelSettings.Defaults(
      Map(AgentRole.Extractor -> Right(chain(paidKey)), AgentRole.Reviewer -> Right(chain(unpriced))),
      Set.empty,
      Right(Vector.empty),
      Right(Map.empty)
    )
    val noOptions = RunOptions(
      fix = None,
      rounds = None,
      title = None,
      kind = None,
      query = None,
      topics = None,
      tags = None,
      modelFor = Vector.empty,
      notes = Vector.empty,
      chainReview = None,
      minSources = None,
      maxArticles = None,
      autoIngest = None,
      hint = None,
      subGoals = None,
      oaBacklog = None
    )
    val reader = new RunOptions.Reader:
      def read(document: RunJobs.Document): Either[Problems, RunOptions] = Right(noOptions)
    def selection(spent: Spending, admissions: Admissions): RunSelection =
      RunSelection(saved, Live.fixed(defaults), picker(spent, fresh, admissions), reader)
    val request = RunService.Request(
      RunJobs.Pipeline("enrich-source"),
      RunJobs.Target("zqsource2000_evidence"),
      RunJobs.Document("{}"),
      RunJobs.Dry.No
    )
    val open = selection(spending(BigDecimal(10)), Admissions.of(Vector.empty, Vector.empty))
    assertEquals(open.usable(request, AgentRole.Extractor, noOptions), Right(()))
    assertEquals(
      open.usable(request, AgentRole.Skeptic, noOptions).left.map(_.toVector),
      Left(Vector(RunOptions.Refused.NoModel(AgentRole.Skeptic)))
    )
    assert(open.usable(request, AgentRole.Reviewer, noOptions).isLeft)
    val overridden = noOptions.modify(_.modelFor).setTo(Vector(RunOptions.Model(AgentRole.Skeptic, chain(local))))
    assertEquals(open.usable(request, AgentRole.Skeptic, overridden), Right(()))
    val named = request.modify(_.specification.model).setTo(Some(RunJobs.Model("openai:unpriced")))
    assert(open.usable(named, AgentRole.Extractor, noOptions).isLeft)
    val spent = spending(BigDecimal("0.5"))
    val dayCap = Admissions.of(
      spent.caps,
      Vector(
        Admissions.Entry(Spending.daily, Spend.At.later(now, -60L), Admissions.Units.usd(Price.Usd.of(BigDecimal(1))))
      )
    )
    assertEquals(selection(spent, dayCap).usable(request, AgentRole.Extractor, noOptions), Right(()))

  test("a runtime plan limit persists its reset and preserves paid fallthrough consent during handoff"):
    val pools = fresh
    val pick = picker(spending(BigDecimal(10)), pools, Admissions.of(Vector.empty, Vector.empty))
    val problem = NonEmptyVector.one(ModelClients.Problem.Limited(plan, Some(ModelClients.Seconds(3600L))))
    val blocked = pick
      .limited(plan, problem)
      .fold(problems => fail(problems.toString), identity)
      .getOrElse(fail("the plan limit must produce an exhausted standing"))
    assertEquals(blocked.plan, Chain.PlanBlocked.Blocked)
    assertEquals(blocked.freesAt, Some(Spend.At.later(now, 3600L)))
    val refused = chosen(pick.pick(chain(plan, paidKey, local), Chain.Fallthrough.Refused, Map(plan -> blocked)))
    assert(refused match
      case Chain.Choice.Picked(model, _)                                 => model == local
      case Chain.Choice.Exhausted(_, _, _, _) | Chain.Choice.Unusable(_) => false)
    val allowed = chosen(pick.pick(chain(plan, paidKey), Chain.Fallthrough.Allowed, Map(plan -> blocked)))
    assert(allowed match
      case Chain.Choice.Picked(model, _)                                 => model == paidKey
      case Chain.Choice.Exhausted(_, _, _, _) | Chain.Choice.Unusable(_) => false)
    assert(chosen(pick.pick(chain(plan, paidKey), Chain.Fallthrough.Refused)) match
      case Chain.Choice.Exhausted(_, frees, _, plan) =>
        plan == Chain.PlanBlocked.Blocked && frees.map(_.at) == blocked.freesAt
      case Chain.Choice.Picked(_, _) | Chain.Choice.Unusable(_) => false)

  test("an allowance skip retains its limit, reserve, settled use and outstanding reservations"):
    val allowances = Allowance.Spec
      .allowances(Allowance.Spec("local:qwen = 1k tokens/1h, reserve 20%"))
      .fold(problems => fail(problems.toString), identity)
    val configured = spending(BigDecimal(10)).modify(_.allowances).setTo(allowances)
    val allowance = allowances.headOption.getOrElse(fail("allowance"))
    val limit = allowance.limits.headOption.getOrElse(fail("limit"))
    val key = Spending.limitKey(allowance.target, limit)
    val admissions = Admissions.of(
      configured.caps,
      Vector(Admissions.Entry(key, Spend.At.later(now, -60L), Admissions.Units.counted(BigInt(700))))
    )
    val _ = admissions
      .reserve(
        Vector(Admissions.Claim(key, Admissions.Bound.Of(Admissions.Units.counted(BigInt(100))))),
        now
      )
      .fold(problems => fail(problems.toString), identity)
    val choice = chosen(picker(configured, fresh, admissions).pick(chain(local, paidKey), Chain.Fallthrough.Refused))
    val passed = choice match
      case Chain.Choice.Picked(model, passed) =>
        assertEquals(model, paidKey)
        passed
      case Chain.Choice.Exhausted(_, _, _, _) | Chain.Choice.Unusable(_) => fail(choice.toString)
    val problems = passed.flatMap(_.why match
      case Chain.Why.Exhausted(problems)                                        => problems.toVector
      case Chain.Why.Unready(_) | Chain.Why.Unavailable(_) | Chain.Why.PlanOnly => Vector.empty)
    problems match
      case Vector(ModelPicker.Problem.Spent(model, exhausted)) =>
        assertEquals(model, local)
        assertEquals(exhausted.standing.cap.key, key)
        assertEquals(Admissions.Units.count(exhausted.standing.settled), BigInt(700))
        assertEquals(Admissions.Units.count(exhausted.standing.reserved), BigInt(100))
        assertEquals(exhausted.allowance, Some(ModelPicker.AllowanceLimit(limit, allowance.reserve)))
      case other => fail(other.toString)

  test("a refused model allowance can hand off with positive headroom without replacing shared budgets"):
    val allowances = Allowance.Spec
      .allowances(Allowance.Spec("local:qwen = 1k tokens/1h"))
      .fold(problems => fail(problems.toString), identity)
    val configured = spending(BigDecimal(10)).modify(_.allowances).setTo(allowances)
    val allowance = allowances.headOption.getOrElse(fail("allowance"))
    val limit = allowance.limits.headOption.getOrElse(fail("limit"))
    val cap = Spending.limitKey(allowance.target, limit)
    val admissions = Admissions.of(
      configured.caps,
      Vector(
        Admissions.Entry(cap, Spend.At.later(now, -60L), Admissions.Units.counted(BigInt(500)))
      )
    )
    val pick = picker(configured, fresh, admissions)
    val chain = this.chain(local, paidKey)
    assertEquals(chosen(pick.pick(chain, Chain.Fallthrough.Refused)), Chain.Choice.Picked(local, Vector.empty))
    val problem = NonEmptyVector.one(
      Admissions.Problem.Refused(
        cap,
        Measure.Tokens,
        bound = Admissions.Units.counted(BigInt(600)),
        available = Admissions.Units.counted(BigInt(500))
      )
    )
    val blocked = pick
      .limited(local, problem)
      .fold(problems => fail(problems.toString), identity)
      .getOrElse(fail("the model allowance must be exhausted for this call"))
    assertEquals(blocked.plan, Chain.PlanBlocked.Clear)
    assertEquals(blocked.freesAt, Some(Spend.At.later(now, 3540L)))
    assert(chosen(pick.pick(chain, Chain.Fallthrough.Refused, Map(local -> blocked))) match
      case Chain.Choice.Picked(model, _)                                 => model == paidKey
      case Chain.Choice.Exhausted(_, _, _, _) | Chain.Choice.Unusable(_) => false)
    assertEquals(chosen(pick.pick(chain, Chain.Fallthrough.Refused)), Chain.Choice.Picked(local, Vector.empty))
    Vector(Spending.daily, Spending.monthly, Spending.runTokens(Budgets.RunId("fixture"))).foreach { key =>
      val shared = NonEmptyVector.one(
        Admissions.Problem.Refused(
          key,
          Measure.Tokens,
          bound = Admissions.Units.counted(BigInt(600)),
          available = Admissions.Units.counted(BigInt(500))
        )
      )
      assertEquals(pick.limited(local, shared), Right(None))
    }

  test("provider failures, mixed failures and another model's limit never request a handoff"):
    val pools = fresh
    val pick = picker(spending(BigDecimal(10)), pools, Admissions.of(Vector.empty, Vector.empty))
    val failed = ModelClients.Problem.Failed(
      plan,
      ModelClients.Failure.Unreachable(
        ModelClients.Url("http://provider.test"),
        ModelClients.Reason("down")
      )
    )
    val limited = ModelClients.Problem.Limited(plan, Some(ModelClients.Seconds(3600L)))
    Vector(
      NonEmptyVector.one(failed),
      NonEmptyVector.of(failed, limited),
      NonEmptyVector.one(ModelClients.Problem.Limited(paidKey, Some(ModelClients.Seconds(3600L))))
    ).foreach(problems => assertEquals(pick.limited(plan, problems), Right(None)))
    assertEquals(pools.state(PlanPool.ClaudePlan), fresh.state(PlanPool.ClaudePlan))

  test("a metered model's own limit rests it across runs until its retry time, then it is picked again"):
    val cooldowns = rested
    val pick = picker(spending(BigDecimal(10)), fresh, Admissions.of(Vector.empty, Vector.empty), cooldowns, clock)
    val blocked = pick
      .limited(paidKey, NonEmptyVector.one(ModelClients.Problem.Limited(paidKey, Some(ModelClients.Seconds(600L)))))
      .fold(problems => fail(problems.toString), identity)
      .getOrElse(fail("a metered model's own limit hands the run to the next model"))
    assertEquals((blocked.freesAt, blocked.plan), (Some(Spend.At.later(now, 600L)), Chain.PlanBlocked.Clear))
    assertEquals(cooldowns.cooling(now), Right(Vector(restingSince(paidKey, Spend.At.later(now, 600L)))))
    val nextRun = chosen(pick.pick(chain(paidKey, local), Chain.Fallthrough.Refused))
    val handedOn = nextRun match
      case Chain.Choice.Picked(model, passed) => model == local && passed.map(_.model) == Vector(paidKey)
      case Chain.Choice.Exhausted(_, _, _, _) | Chain.Choice.Unusable(_) => false
    assert(handedOn, nextRun.toString)
    val viewed =
      pick.view(chain(paidKey, local), Chain.Fallthrough.Refused).fold(problems => fail(problems.toString), identity)
    assertEquals(
      viewed.standings.headOption,
      Some(
        paidKey -> Chain.Standing.Exhausted(
          NonEmptyVector.one(ModelPicker.Problem.Cooling(paidKey, Spend.At.later(now, 600L))),
          Some(Spend.At.later(now, 600L)),
          None,
          Chain.PlanBlocked.Clear
        )
      )
    )
    val afterRest =
      picker(spending(BigDecimal(10)), fresh, Admissions.of(Vector.empty, Vector.empty), cooldowns, later(600L))
    assertEquals(
      chosen(afterRest.pick(chain(paidKey, local), Chain.Fallthrough.Refused)),
      Chain.Choice.Picked(paidKey, Vector.empty)
    )
    assertEquals(afterRest.cooling, Right(Vector.empty))

  test("a limit with no time rests the model for limit-cooldown-minutes, and a reset already past does too"):
    val cooldowns = rested
    val pick = picker(spending(BigDecimal(10)), fresh, Admissions.of(Vector.empty, Vector.empty), cooldowns, clock)
    val _ = pick.limited(local, NonEmptyVector.one(ModelClients.Problem.Limited(local, None)))
    val past = ModelClients.Seconds(1_797_764_400L)
    val _ = pick.limited(paidKey, NonEmptyVector.one(ModelClients.Problem.LimitedUntil(paidKey, past)))
    assertEquals(
      cooldowns.cooling(now),
      Right(
        Vector(
          restingSince(paidKey, Spend.At.later(now, 3_600L)),
          restingSince(local, Spend.At.later(now, 3_600L))
        )
      )
    )
    assertEquals(pick.cooling.map(_.map(_.model)), Right(Vector(paidKey, local)))

  test("a plan model's limit rests it until the reset; a usable reading taken since lifts the rest early"):
    val pools = fresh
    val cooldowns = rested
    val pick = picker(spending(BigDecimal(10)), pools, Admissions.of(Vector.empty, Vector.empty), cooldowns, clock)
    val reset = ModelClients.Seconds(1_797_778_800L)
    val _ = pick.limited(plan, NonEmptyVector.one(ModelClients.Problem.LimitedUntil(plan, reset)))
    val until = Spend.At.of(Instant.parse("2026-12-20T15:00:00Z"))
    assertEquals(cooldowns.cooling(now), Right(Vector(restingSince(plan, until))))
    val stale = used(10).modify(_.observedAt).setTo(Spend.At.later(now, -60L))
    assertEquals(pools.refuse(PlanPool.ClaudePlan, None, None), Right(()))
    assertEquals(pools.record(PlanPool.ClaudePlan, Vector(stale)), Right(()))
    assert(chosen(pick.pick(chain(plan, local), Chain.Fallthrough.Refused)) match
      case Chain.Choice.Picked(model, _)                                 => model == local
      case Chain.Choice.Exhausted(_, _, _, _) | Chain.Choice.Unusable(_) => false)
    val afterwards = later(120L)
    val fresher = used(10).modify(_.observedAt).setTo(Spend.At.later(now, 60L))
    assertEquals(pools.record(PlanPool.ClaudePlan, Vector(fresher)), Right(()))
    val next = picker(spending(BigDecimal(10)), pools, Admissions.of(Vector.empty, Vector.empty), cooldowns, afterwards)
    assertEquals(next.cooling, Right(Vector.empty))
    assertEquals(cooldowns.cooling(Spend.At.now(afterwards)), Right(Vector.empty))
    assertEquals(
      chosen(next.pick(chain(plan, local), Chain.Fallthrough.Refused)),
      Chain.Choice.Picked(plan, Vector.empty)
    )

  test("law: a paid model after a blocked plan is picked only with the role's fallthrough"):
    val result = Test.check(
      Test.Parameters.default.withMinSuccessfulTests(300),
      Prop.forAll(
        Gen.pick(3, Vector(plan, paidKey, local, unpriced)).map(_.toVector),
        Gen.oneOf(true, false),
        Gen.oneOf(Chain.Fallthrough.values.toVector)
      ) { (models, blocked, fallthrough) =>
        val pools = if blocked then below else fresh
        val choice = chosen(
          picker(spending(BigDecimal(10)), pools, Admissions.of(Vector.empty, Vector.empty))
            .pick(Chain.of(models).getOrElse(fail("chain")), fallthrough)
        )
        val afterPlan = models.indexOf(plan) >= 0 && blocked
        choice match
          case Chain.Choice.Picked(model, _) =>
            !(model == paidKey && afterPlan && models.indexOf(plan) < models.indexOf(paidKey)) ||
            fallthrough == Chain.Fallthrough.Allowed
          case Chain.Choice.Exhausted(_, _, _, _) | Chain.Choice.Unusable(_) => true
      }
    )
    assert(result.passed, result.status.toString)

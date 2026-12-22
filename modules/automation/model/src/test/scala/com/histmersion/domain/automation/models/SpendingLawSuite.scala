package com.histmersion
package domain.automation.models

import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import java.time.{Clock, Instant, ZoneOffset}
import java.util.concurrent.atomic.AtomicInteger

final class SpendingLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(1_000), property)
    assert(result.passed, result.status.toString)

  private val clock = Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC)
  private val now = Spend.At.now(clock)
  private val price = Price(
    input = Price.Rate.of(BigDecimal(3)),
    output = Price.Rate.of(BigDecimal(15)),
    cacheRead = None,
    cacheWrite = None
  )
  private val budgets = Budgets(
    dailyUsd = Budgets.Usd.of(BigDecimal(10)),
    monthlyUsd = Budgets.Usd.of(BigDecimal(150)),
    run = Budgets.PerRun(Budgets.Usd.of(BigDecimal(2)), Usage.Tokens.of(400_000L)),
    cacheRead = ReservingClient.Weight.of(BigDecimal("0.1")),
    overhead = Usage.Tokens.of(1024L)
  )

  private def ref(wire: String): ModelRef =
    ModelRef.Wire.parsed(ModelRef.Wire.lift.carried(Misread.Text.of(wire))).getOrElse(fail(wire))

  private def usage(input: Long, output: Long): Usage =
    Usage(
      input = Usage.Tokens.of(input),
      output = Usage.Tokens.of(output),
      cacheRead = Usage.Tokens.none,
      cacheWrite = Usage.Tokens.none,
      reasoning = Usage.Tokens.none
    )

  private def allowance(spec: String): Allowance =
    Allowance.Spec
      .allowances(Allowance.Spec.lift.carried(Misread.Text.of(spec)))
      .toOption
      .flatMap(_.headOption)
      .getOrElse(fail(spec))

  private def spending(allowances: Vector[Allowance], logins: PlanPool.Logins): Spending =
    Spending(
      budgets,
      allowances,
      Vector.empty,
      Map(ModelRef.Model("sonnet") -> price, ModelRef.Model("openai/gpt-5") -> price, ModelRef.Model("m") -> price),
      logins
    )

  private val logins: Gen[PlanPool.Logins] =
    for
      claude <- Gen.oneOf(PlanPool.Login.values.toVector)
      codex <- Gen.oneOf(PlanPool.Login.values.toVector)
      opencode <- Gen.oneOf(PlanPool.Login.values.toVector)
    yield PlanPool.Logins(claudeCode = claude, codex = codex, opencode = opencode)

  private val refs: Gen[ModelRef] =
    for
      provider <- Gen.oneOf("claude-code", "codex", "opencode", "anthropic", "openai", "local")
      model <- Gen.oneOf("sonnet", "openai/gpt-5", "m")
    yield ref(s"$provider:$model")

  private val kinds: Gen[Spending.Kind] = Gen.oneOf(Spending.Kind.values.toVector)

  private val allowanceSets: Gen[Vector[Allowance]] =
    Gen
      .someOf(
        "claude-code:* = 2M tokens/5h, reserve 20%",
        "anthropic:* = 5 usd/day, 500k tokens/7d",
        "anthropic:sonnet = 1 usd/5h",
        "openai:m = 100k tokens/day, reserve 10%"
      )
      .map(_.toVector.map(allowance))

  private val runs: Gen[Option[Budgets.Run]] =
    Gen.option(
      Gen.alphaLowerStr.map(id => Budgets.Run(Budgets.RunId.lift.carried(Misread.Text.of(s"run$id")), budgets.run))
    )

  test("a model on a plan pool claims no token or USD cap, whatever the kind of call or the allowances (owner, Q2)"):
    holds(Prop.forAll(refs, logins, kinds, allowanceSets, runs) { (model, login, kind, allowances, run) =>
      val spent = spending(allowances, login)
      PlanPool.of(model, login).isEmpty || spent.counted(model, kind, run) == Right(Vector.empty)
    })

  test("a metered command-line step has no bound a provider enforces, so it is refused before anything is held"):
    holds(Prop.forAll(refs, logins, allowanceSets, runs) { (model, login, allowances, run) =>
      val spent = spending(allowances, login)
      PlanPool.of(model, login).nonEmpty ||
      (spent.counted(model, Spending.Kind.Step, run) match
        case Left(problems) =>
          problems.toVector match
            case Vector(Spending.Problem.UnboundedStep(refused)) => refused == model
            case _                                               => false
        case Right(_) => false)
    })

  test("a metered turn claims the day and month caps, every limit of every allowance covering it once, and its run"):
    holds(Prop.forAll(refs, logins, allowanceSets, runs) { (model, login, allowances, run) =>
      val spent = spending(allowances, login)
      PlanPool.of(model, login).nonEmpty || {
        val claimed = spent.counted(model, Spending.Kind.Turns, run).getOrElse(Vector.empty)
        val expected = 2 + allowances.filter(_.target.covers(model)).map(_.limits.length).sum + run.fold(0)(_ => 2)
        val keys = claimed.map {
          case ReservingClient.Counted.Tokens(cap)          => cap
          case ReservingClient.Counted.BudgetTokens(cap, _) => cap
          case ReservingClient.Counted.Usd(cap)             => cap
        }
        claimed.length == expected && keys.distinct.length == keys.length &&
        keys.forall(key => (spent.caps ++ run.toVector.flatMap(spent.runCaps)).exists(_.key == key))
      }
    })

  test("a cap is the limit less its reserve, rounded down, and never negative"):
    holds(Prop.forAll(allowanceSets) { allowances =>
      val spent = spending(allowances, PlanPool.Logins.plans)
      allowances.forall(each =>
        each.limits.forall { limit =>
          val key = Spending.limitKey(each.target, limit)
          spent.caps.filter(_.key == key).forall { cap =>
            val full = Measure.whole(limit.measure, Limit.Amount.value(limit.amount))
            val kept = Admissions.Units.count(cap.limit)
            kept >= 0 && kept <= full &&
            (Allowance.Reserve.percent(each.reserve) > 0 || kept == full)
          }
        }
      )
    })

  test("an unpriced metered model is refused; a model under an unreadable allowance is refused"):
    val spent = spending(Vector.empty, PlanPool.Logins.plans)
    assertEquals(
      spent.counted(ref("anthropic:haiku"), Spending.Kind.Turns, None),
      Left(NonEmptyVector.one(Spending.Problem.Unpriced(ref("anthropic:haiku"))))
    )
    val blocked =
      Spending(budgets, Vector.empty, Vector(Allowance.Target.Wire("anthropic:*")), spent.prices, spent.logins)
    assertEquals(
      blocked.counted(ref("anthropic:sonnet"), Spending.Kind.Turns, None),
      Left(
        NonEmptyVector.one(Spending.Problem.Unreadable(ref("anthropic:sonnet"), Allowance.Target.Wire("anthropic:*")))
      )
    )
    assert(blocked.counted(ref("openai:m"), Spending.Kind.Turns, None).isRight)

  test("history read back counts a metered step's spend on its caps and a plan step on none"):
    holds(Prop.forAll(refs, logins, allowanceSets, Gen.choose(0L, 50_000L), Gen.choose(0, 5_000_000)) {
      (model, login, allowances, tokens, nanos) =>
        val spent = spending(allowances, login)
        val usd = Price.Usd.of(BigDecimal(nanos) / BigDecimal(10).pow(9))
        val step = Spending.Step(
          model.wire,
          now,
          usage(input = tokens, output = tokens),
          usd
        )
        val entries = spent.entries(step)
        if PlanPool.of(model, login).nonEmpty then entries.isEmpty
        else
          entries.forall(entry => spent.caps.exists(_.key == entry.cap) && Admissions.Units.count(entry.units) > 0) &&
          entries.count(_.cap == Spending.daily) == (if nanos > 0 then 1 else 0)
    })

  test("a run's caps outlive every reconfigure of the standing caps and leave only with the run"):
    holds(Prop.forAll(allowanceSets, allowanceSets, Gen.alphaLowerStr) { (before, after, id) =>
      val open = Budgets.Run(Budgets.RunId.lift.carried(Misread.Text.of(s"run$id")), budgets.run)
      val first = spending(before, PlanPool.Logins.plans)
      val admissions = Admissions.of(first.caps, Vector.empty)
      admissions.include(first.runCaps(open))
      admissions.configure(spending(after, PlanPool.Logins.plans).caps)
      val keys = admissions.standing(now).map(_.cap.key).toSet
      val kept = first.runCaps(open).forall(cap => keys.contains(cap.key)) &&
        spending(after, PlanPool.Logins.plans).caps.forall(cap => keys.contains(cap.key))
      admissions.exclude(first.runCaps(open).map(_.key))
      kept && admissions.standing(now).map(_.cap.key).toSet.intersect(first.runCaps(open).map(_.key).toSet).isEmpty
    })

  final private class Listing(asked: AtomicInteger) extends ModelClients:
    def client(model: ModelRef): Either[Problems, ModelClient] = Right(new ModelClient:
      def ref: ModelRef = model
      def features: Set[ModelClient.Feature] = Set.empty
      def turn(request: ModelTurn.Request): Either[Problems, ModelTurn] =
        val _ = asked.incrementAndGet()
        Right(
          ModelTurn(
            None,
            Vector.empty,
            ModelTurn.Stop.EndTurn,
            Some(usage(input = 10L, output = 10L)),
            ModelTurn.ServedBy("m")
          )
        ))
    def providers: Either[Problems, Vector[ModelClients.Provider]] = Right(Vector.empty)
    def models(provider: ModelRef.Provider): Either[Problems, Vector[ModelRef]] = Right(Vector.empty)
    def doctor(ref: ModelRef, reach: ModelClients.Reach): Either[Problems, ModelClients.Doctor] =
      Right(ModelClients.Doctor(ref, Vector.empty, Vector.empty))

  private def request(maxTokens: Int): ModelTurn.Request =
    ModelTurn.Request(
      system = ToolLoop.System("s"),
      messages = Vector(Message.User(Message.Text("hello"))),
      tools = Vector.empty,
      answer = Answer.Shape(Answer.Schema("{}"), None),
      maxTokens = ToolLoop.MaxTokens.of(maxTokens),
      iteration = ToolLoop.Iteration(1),
      maxIterations = ToolLoop.Iteration(4)
    )

  test("every client the composition hands out reserves first: a call past the day's cap never reaches the provider"):
    val asked = AtomicInteger(0)
    val tight = Spending(
      Budgets(
        dailyUsd = Budgets.Usd.of(BigDecimal("0.01")),
        monthlyUsd = budgets.monthlyUsd,
        run = budgets.run,
        cacheRead = budgets.cacheRead,
        overhead = budgets.overhead
      ),
      Vector.empty,
      Vector.empty,
      Map(ModelRef.Model("m") -> price),
      PlanPool.Logins.plans
    )
    val settings = new ReservingClients.Settings:
      def spending: Either[Problems, Spending] = Right(tight)
    val clients = ReservingClients(Listing(asked), Admissions.of(Vector.empty, Vector.empty), settings, None, clock)
    val small = clients.client(ref("openai:m")).flatMap(_.turn(request(64)))
    assert(small.isRight, small.toString)
    val large = clients.client(ref("openai:m")).flatMap(_.turn(request(4_000)))
    val refusedOnDay = large match
      case Left(problems) =>
        problems.toVector.exists {
          case Admissions.Problem.Refused(cap, _, _, _) => cap == Spending.daily
          case _                                        => false
        }
      case Right(_) => false
    assert(refusedOnDay, large.toString)
    assertEquals(asked.get(), 1)
    assert(clients.client(ref("claude-code:sonnet")).isRight)

  test("run recovery counts weighted metered tokens and stored cost while leaving plan steps unclaimed"):
    val configured = spending(Vector.empty, PlanPool.Logins.plans)
    val run = Budgets.RunId("restored")
    val used = Usage(
      input = Usage.Tokens(100L),
      output = Usage.Tokens(5L),
      cacheRead = Usage.Tokens(40L),
      cacheWrite = Usage.Tokens(10L),
      reasoning = Usage.Tokens.none
    )
    val stored = Price.Usd.of(BigDecimal("0.25"))
    val steps = Vector(
      Spending.Step(ModelRef.Wire("openai:m"), now, used, stored),
      Spending.Step(ModelRef.Wire("local:m"), now, used, Price.Usd.none),
      Spending.Step(ModelRef.Wire("claude-code:sonnet"), now, used, stored)
    )
    val history = configured.runHistory(run, steps).fold(problems => fail(problems.toString), identity)
    assertEquals(
      history,
      Vector(
        Admissions.Entry(Spending.runTokens(run), now, Admissions.Units.counted(BigInt(69))),
        Admissions.Entry(Spending.runUsd(run), now, Admissions.Units.usd(stored)),
        Admissions.Entry(Spending.runTokens(run), now, Admissions.Units.counted(BigInt(69)))
      )
    )
    assert(configured.runHistory(run, Vector(Spending.Step(ModelRef.Wire("unqualified"), now, used, stored))).isLeft)
    assert(configured.runHistory(run, Vector(Spending.Step(ModelRef.Wire("openai:unknown"), now, used, stored))).isLeft)

  test("unrecovered admissions refuse standings and both metered and plan clients"):
    val configured = spending(Vector.empty, PlanPool.Logins.plans)
    val settings = new ReservingClients.Settings:
      def spending: Either[Problems, Spending] = Right(configured)
    val admissions = Admissions.of(configured.caps, Vector.empty)
    val calls = AtomicInteger(0)
    val clients = ReservingClients(Listing(calls), admissions, settings, None, clock)
    admissions.invalidate()
    assert(clients.standing.isLeft)
    assert(clients.client(ref("openai:m")).isLeft)
    assert(clients.client(ref("claude-code:sonnet")).isLeft)
    assertEquals(calls.get(), 0)

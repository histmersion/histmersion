package com.histmersion
package domain.automation.models

import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import java.time.{Clock, Instant, ZoneOffset}
import java.util.concurrent.atomic.AtomicReference

final class ReservingClientSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(1_000), property)
    assert(result.passed, result.status.toString)

  private val clock = Clock.fixed(Instant.parse("2026-12-19T12:00:00Z"), ZoneOffset.UTC)
  private val now = Spend.At.now(clock)
  private val run = Admissions.Cap.Key("run-tokens")
  private val budget = Admissions.Cap.Key("run-budget")
  private val daily = Admissions.Cap.Key("daily-usd")
  private val price = Price(
    input = Price.Rate.of(BigDecimal(3)),
    output = Price.Rate.of(BigDecimal(15)),
    cacheRead = Some(Price.Rate.of(BigDecimal("0.3"))),
    cacheWrite = Some(Price.Rate.of(BigDecimal("3.75")))
  )
  private val terms = ReservingClient.Terms(Billing.Metered(price), Usage.Tokens.of(64L))
  private val counted: Vector[ReservingClient.Counted] = Vector(
    ReservingClient.Counted.Tokens(run),
    ReservingClient.Counted.BudgetTokens(budget, ReservingClient.Weight.of(BigDecimal("0.1"))),
    ReservingClient.Counted.Usd(daily)
  )

  private def gate(limit: Long): Admissions =
    Admissions.of(
      Vector(
        Admissions.Cap(run, Measure.Tokens, Admissions.Units.counted(BigInt(limit)), None),
        Admissions.Cap(budget, Measure.Tokens, Admissions.Units.counted(BigInt(limit)), None),
        Admissions.Cap(daily, Measure.Usd, Admissions.Units.of(Measure.Usd, BigDecimal(1)), Some(Window.Day))
      ),
      Vector.empty
    )

  private def usage(input: Long, output: Long, cacheRead: Long): Usage =
    Usage(
      input = Usage.Tokens.of(input),
      output = Usage.Tokens.of(output),
      cacheRead = Usage.Tokens.of(cacheRead),
      cacheWrite = Usage.Tokens.none,
      reasoning = Usage.Tokens.none
    )

  private def request(prompt: String, maxTokens: Int): ModelTurn.Request =
    ModelTurn.Request(
      system = ToolLoop.System("s"),
      messages = Vector(Message.User(Message.Text.lift.carried(Misread.Text.of(prompt)))),
      tools = Vector.empty,
      answer = Answer.Shape(Answer.Schema("{}"), None),
      maxTokens = ToolLoop.MaxTokens.of(maxTokens),
      iteration = ToolLoop.Iteration(1),
      maxIterations = ToolLoop.Iteration(4)
    )

  final private class Scripted(
      answer: AtomicReference[Admissions] -> Either[Problems, ModelTurn],
      seen: AtomicReference[Admissions]
  ) extends ModelClient:
    private val seenWhileAsked: AtomicReference[Vector[Vector[Admissions.Standing]]] = AtomicReference(Vector.empty)
    def asked: Vector[Vector[Admissions.Standing]] = seenWhileAsked.get()
    def ref: ModelRef = ModelRef(ModelRef.Provider("scripted"), ModelRef.Model("m"))
    def features: Set[ModelClient.Feature] = Set.empty
    def turn(request: ModelTurn.Request): Either[Problems, ModelTurn] =
      val _ = seenWhileAsked.updateAndGet(_ :+ seen.get().standing(now))
      answer(seen)

  private def answered(used: Option[Usage]): Either[Problems, ModelTurn] =
    Right(ModelTurn(None, Vector.empty, ModelTurn.Stop.EndTurn, used, ModelTurn.ServedBy("m")))

  private def held(standings: Vector[Admissions.Standing], key: Admissions.Cap.Key): BigInt =
    standings.filter(_.cap.key == key).map(standing => Admissions.Units.count(standing.reserved)).sum

  private def settled(admissions: Admissions, key: Admissions.Cap.Key): BigInt =
    admissions.standing(now).filter(_.cap.key == key).map(standing => Admissions.Units.count(standing.settled)).sum

  test("the bound is reserved while the call runs, and the actual use settled after it"):
    val admissions = gate(100_000L)
    val seen = AtomicReference(admissions)
    val client = Scripted(_ => answered(Some(usage(input = 30L, output = 20L, cacheRead = 10L))), seen)
    val sent = request("hello", maxTokens = 100)
    val bound = terms.bound(sent)
    val answer = ReservingClient(client, admissions, counted, terms, clock).turn(sent)
    assert(answer.isRight)
    assertEquals(client.asked.map(standings => held(standings, run)), Vector(Admissions.Units.count(bound.tokens)))
    assertEquals(settled(admissions, run), BigInt(50))
    assertEquals(settled(admissions, budget), BigInt(41))
    assertEquals(admissions.standing(now).map(standing => Admissions.Units.count(standing.reserved)).sum, BigInt(0))

  test("a call that does not fit is refused before the client is asked"):
    val admissions = gate(10L)
    val seen = AtomicReference(admissions)
    val client = Scripted(_ => answered(Some(usage(input = 1L, output = 1L, cacheRead = 0L))), seen)
    val answer = ReservingClient(client, admissions, counted, terms, clock).turn(request("hello", maxTokens = 100))
    assert(answer.left.exists(_.toVector.exists {
      case Admissions.Problem.Refused(cap, _, _, _) => cap == run
      case Admissions.Problem.Unbounded(_)          => false
    }))
    assertEquals(client.asked.length, 0)

  test("run client factories retain independent run caps across concurrent settings refreshes"):
    val admissions = Admissions.of(Vector.empty, Vector.empty)
    val seen = AtomicReference(admissions)
    val scripted = Scripted(_ => answered(Some(usage(input = 30L, output = 20L, cacheRead = 0L))), seen)
    val clients = new ModelClients:
      def client(ref: ModelRef): Either[Problems, ModelClient] = Right(scripted)
      def providers: Either[Problems, Vector[ModelClients.Provider]] = Right(Vector.empty)
      def models(provider: ModelRef.Provider): Either[Problems, Vector[ModelRef]] = Right(Vector.empty)
      def doctor(ref: ModelRef, reach: ModelClients.Reach): Either[Problems, ModelClients.Doctor] =
        Right(ModelClients.Doctor(ref, Vector.empty, Vector.empty))
    val budgets = Budgets(
      dailyUsd = Budgets.Usd.of(BigDecimal(10)),
      monthlyUsd = Budgets.Usd.of(BigDecimal(10)),
      Budgets.PerRun(Budgets.Usd.of(BigDecimal(1)), Usage.Tokens.of(100L)),
      ReservingClient.Weight.of(BigDecimal(1)),
      Usage.Tokens.of(64L)
    )
    val settings = new ReservingClients.Settings:
      def spending: Either[Problems, Spending] =
        Right(Spending(budgets, Vector.empty, Vector.empty, Map(scripted.ref.model -> price), PlanPool.Logins.plans))
    val first =
      ReservingClients(clients, admissions, settings, Some(Budgets.Run(Budgets.RunId("a"), budgets.run)), clock)
    val second =
      ReservingClients(clients, admissions, settings, Some(Budgets.Run(Budgets.RunId("b"), budgets.run)), clock)
    val sent = request("hello", maxTokens = 10)
    assert(first.client(scripted.ref).flatMap(_.turn(sent)).isRight)
    assert(first.client(scripted.ref).flatMap(_.turn(sent)).isLeft)
    assert(second.client(scripted.ref).flatMap(_.turn(sent)).isRight)
    assert(first.client(scripted.ref).flatMap(_.turn(sent)).isLeft)
    assert(second.client(scripted.ref).flatMap(_.turn(sent)).isLeft)
    assertEquals(scripted.asked.length, 2)

  test("a failed call without usage settles its whole bound; a thrown one too, and nothing stays held"):
    val admissions = gate(100_000L)
    val seen = AtomicReference(admissions)
    val sent = request("hello", maxTokens = 100)
    val bound = Admissions.Units.count(terms.bound(sent).tokens)
    val failing = Scripted(
      _ =>
        Left(
          NonEmptyVector.one(ModelClients.Problem.Limited(ModelRef(ModelRef.Provider("p"), ModelRef.Model("m")), None))
        ),
      seen
    )
    assert(ReservingClient(failing, admissions, counted, terms, clock).turn(sent).isLeft)
    assertEquals(settled(admissions, run), bound)
    val throwing = Scripted(_ => throw IllegalStateException("scripted"), seen)
    val _ = intercept[IllegalStateException](ReservingClient(throwing, admissions, counted, terms, clock).turn(sent))
    assertEquals(settled(admissions, run), bound * 2)
    assertEquals(admissions.standing(now).map(standing => Admissions.Units.count(standing.reserved)).sum, BigInt(0))

  test("M6: a failed call whose provider reports its usage settles that usage and releases the rest of the bound"):
    val admissions = gate(100_000L)
    val seen = AtomicReference(admissions)
    val sent = request("hello", maxTokens = 100)
    val failing = Scripted(
      _ =>
        Left(
          NonEmptyVector
            .one(ModelClients.Problem.Limited(ModelRef(ModelRef.Provider("p"), ModelRef.Model("m")), None))
            .appended(ModelClient.Charged(usage(input = 12L, output = 3L, cacheRead = 0L)))
        ),
      seen
    )
    assert(ReservingClient(failing, admissions, counted, terms, clock).turn(sent).isLeft)
    assertEquals(settled(admissions, run), BigInt(15))
    assertEquals(admissions.standing(now).map(standing => Admissions.Units.count(standing.reserved)).sum, BigInt(0))

  test("M5: replacing the ledger (a restore) keeps the calls in flight reserved and settles them afterwards"):
    val admissions = gate(1_000L)
    val caps = admissions.standing(now).map(_.cap)
    val claim = Admissions.Claim(run, Admissions.Bound.Of(Admissions.Units.counted(BigInt(600))))
    val inFlight = admissions.reserve(Vector(claim), now).fold(problems => fail(problems.toString), identity)
    admissions.invalidate()
    assert(admissions.reserve(Vector(claim), now).isLeft, "a recovering ledger admits nothing")
    admissions.replace(caps, Vector.empty)
    assertEquals(held(admissions.standing(now), run), BigInt(600))
    assert(admissions.reserve(Vector(claim), now).isLeft, "the call in flight still counts against the cap")
    val spent = Map(run -> Admissions.Units.counted(BigInt(42)))
    assertEquals(
      admissions.settle(inFlight, spent, now),
      Admissions.Settled.Recorded(Admissions.Units.counted(BigInt(558)), Vector.empty)
    )
    assertEquals(settled(admissions, run), BigInt(42))
    assertEquals(held(admissions.standing(now), run), BigInt(0))

  test("M5: a call that settles while the ledger is recovering keeps its spend once the ledger is replaced"):
    val admissions = gate(1_000L)
    val caps = admissions.standing(now).map(_.cap)
    val claim = Admissions.Claim(run, Admissions.Bound.Of(Admissions.Units.counted(BigInt(600))))
    val inFlight = admissions.reserve(Vector(claim), now).fold(problems => fail(problems.toString), identity)
    admissions.invalidate()
    val _ = admissions.settle(inFlight, Map(run -> Admissions.Units.counted(BigInt(42))), now)
    admissions.replace(caps, Vector.empty)
    assertEquals(settled(admissions, run), BigInt(42))
    assertEquals(held(admissions.standing(now), run), BigInt(0))

  test("the bound covers every byte sent, the overhead and the output limit, priced at the dearest input rate"):
    holds(Prop.forAll(Gen.asciiPrintableStr, Gen.choose(1, 4_096)) { (prompt, maxTokens) =>
      val sent = request(prompt, maxTokens)
      val bound = terms.bound(sent)
      val bytes = 1L + prompt.getBytes("UTF-8").length + 2L
      val tokens = bytes + 64L + maxTokens
      Admissions.Units.count(bound.tokens) == BigInt(tokens) &&
      Admissions.Units.count(bound.usd) ==
        Admissions.Units.count(
          Admissions.Units.of(
            Measure.Usd,
            (BigDecimal(bytes + 64L) * BigDecimal("3.75") + BigDecimal(maxTokens) * BigDecimal(15)) / BigDecimal(
              1_000_000
            )
          )
        )
    })

  test("a provider that keeps within its bound never overruns: the settled use is at most what was reserved"):
    holds(Prop.forAll(Gen.choose(0L, 500L), Gen.choose(0L, 100L), Gen.choose(0L, 500L)) { (input, output, cacheRead) =>
      val admissions = gate(1_000_000L)
      val sent = request("x" * 600, maxTokens = 100)
      val use = usage(input = input, output = output, cacheRead = cacheRead.min(input))
      val client = Scripted(_ => answered(Some(use)), AtomicReference(admissions))
      val _ = ReservingClient(client, admissions, counted, terms, clock).turn(sent)
      val bound = terms.bound(sent)
      settled(admissions, run) <= Admissions.Units.count(bound.tokens) &&
      settled(admissions, budget) <= settled(admissions, run) &&
      settled(admissions, daily) <= Admissions.Units.count(bound.usd)
    })

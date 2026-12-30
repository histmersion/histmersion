package com.histmersion
package domain.automation.models

import api.automation.models.{DoctorInfo, ModelsInfo, ProbeInfo}
import domain.automation.agents.{AgentRole, AgentTool, ProbeTools, ToolName}
import domain.kernel.problem.Problems
import kernel.Newtype
import kernel.boundary.text.Show.shown
import util.database.SharedMemory
import util.runtime.Live

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, JsonReaderException}
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.concurrent.atomic.AtomicReference

import scala.util.Random

final class ProviderControllersSuite extends FunSuite:
  import ProviderControllersSuite.*

  private val clock = Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC)

  private val empty = """{"citekey":"zzprobe1956_catalogue","title":"","year":null}"""
  private val right = """{"citekey":"zzprobe1956_catalogue","title":"A Catalogue of Fishes","year":1956}"""

  private val defaults = ModelSettings.Defaults(
    chains = Map(AgentRole.Probe -> Chain.Spec.chain(Chain.Spec("local:zzProbe"))),
    fallthrough = Set.empty,
    allowances = Right(Vector.empty),
    prices = Right(
      Map(
        ModelRef.Model("zzProbe") -> Price(
          input = Price.Rate.of(BigDecimal(0)),
          output = Price.Rate.of(BigDecimal(0)),
          cacheRead = None,
          cacheWrite = None
        )
      )
    )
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

  private val probeAnswer: Answer[ProbeInfo.Answer] = new Answer[ProbeInfo.Answer]:
    def shape: Answer.Shape = ProviderControllers.shape
    def decode(text: Message.Text): Either[Answer.Decoding, ProbeInfo.Answer] =
      try Right(readFromString[ProbeInfo.Answer](Message.Text.written(text)))
      catch case _: JsonReaderException => Left(Answer.Decoding.NotSchema)

  final private class Scripted(answers: Vector[String]) extends ModelClients:
    private val asked: AtomicReference[Vector[ModelTurn.Request]] = AtomicReference(Vector.empty)
    def requests: Vector[ModelTurn.Request] = asked.get()
    def client(model: ModelRef): Either[Problems, ModelClient] = Right(new ModelClient:
      def ref: ModelRef = model
      def features: Set[ModelClient.Feature] = Set(ModelClient.Feature.Tools)
      def turn(request: ModelTurn.Request): Either[Problems, ModelTurn] =
        val seen = asked.updateAndGet(_ :+ request)
        val said = answers(seen.length.min(answers.length) - 1)
        Right(
          ModelTurn(
            Some(Message.Text.lift.carried(Said.of(said))),
            Vector.empty,
            ModelTurn.Stop.EndTurn,
            Some(Usage(Usage.Tokens(100L), Usage.Tokens(10L), Usage.Tokens(0L), Usage.Tokens(0L), Usage.Tokens(0L))),
            ModelTurn.ServedBy("zzProbe")
          )
        ))
    def providers: Either[Problems, Vector[ModelClients.Provider]] = Right(
      Vector(
        ModelClients.Provider(
          ModelRef.Provider("local"),
          ModelClients.PluginName("ai-local"),
          ModelClients.Title("Local models"),
          ModelClients.Title(""),
          Set.empty,
          ModelClients.State.Registered
        ),
        ModelClients.Provider(
          ModelRef.Provider("codex"),
          ModelClients.PluginName("ai-codex"),
          ModelClients.Title("ai-codex"),
          ModelClients.Title(""),
          Set.empty,
          ModelClients.State.SwitchedOff
        )
      )
    )
    def models(provider: ModelRef.Provider): Either[Problems, Vector[ModelRef]] =
      Right(Vector(ModelRef(provider, ModelRef.Model("zzProbe")), ModelRef(provider, ModelRef.Model("other"))))
    def doctor(ref: ModelRef, reach: ModelClients.Reach): Either[Problems, ModelClients.Doctor] =
      Right(
        ModelClients.Doctor(
          ref,
          Vector.empty,
          Vector(
            ModelClients.Check(ModelClients.Title("base URL"), ModelClients.Check.Level.Ok, ModelClients.Title("set"))
          )
        )
      )

  private object Fishes extends ProviderControllers.Subjects:
    def subject(citekey: ProbeInfo.Citekey): Either[Problems, ProviderControllers.Subject] =
      Right(
        ProviderControllers.Subject(
          ProbeInfo.Citekey("zzprobe1956_catalogue"),
          ProbeInfo.Title("A Catalogue of Fishes"),
          Some(ProbeInfo.Year(1956L))
        )
      )
    def matches(subject: ProviderControllers.Subject, answer: ProbeInfo.Answer): ProbeInfo.Matches =
      if answer.title == subject.title && answer.year == subject.year then ProbeInfo.Matches.Matches
      else ProbeInfo.Matches.Differs
    def system: Either[Problems, ToolLoop.System] = Right(ToolLoop.System("SYSTEM"))

  private object Tools extends ProbeTools.Lender:
    def lent[A](failed: Problems -> Message.Text)(work: (Vector[ModelTurn.Offered], ToolLoop.Runner^) => A): A =
      work(
        Vector(
          ModelTurn.Offered(
            ToolName("get_source"),
            AgentTool.Contribution.Description("Read one source"),
            AgentTool.Contribution.Schema("{}")
          )
        ),
        (_: Message.Call) => Message.Text("# A Catalogue of Fishes (1956)")
      )

  private def controllers(
      clients: ModelClients,
      retries: Int,
      configured: ModelSettings.Defaults = defaults
  ): ProviderControllers =
    val saved = ModelSettingsService.InMemory(SharedMemory().cell(ModelSettings.none))
    val pools = PlanPoolService.InMemory(SharedMemory().cell(PlanPoolService.Pools.none))
    val spending = new ReservingClients.Settings:
      def spending: Either[Problems, Spending] =
        saved.saved.flatMap(settings => Spending.of(budgets, PlanPool.Logins.plans, settings, configured))
    val refresh = PlanRefresh(pools, PlanRefresh.Reader.none, Live.fixed(plans), clock)
    val picker = ModelPicker(
      clients,
      spending,
      Admissions.of(Vector.empty, Vector.empty),
      refresh,
      ModelCooldownService.InMemory(SharedMemory().cell(Map.empty)),
      clock
    )
    ProviderControllers(
      saved,
      Live.fixed(configured),
      picker,
      clients,
      spending,
      Fishes,
      Tools,
      probeAnswer,
      Live.fixed(
        ModelStep.Limits(
          ToolLoop.Iteration(6),
          ToolLoop.MaxTokens(4096),
          ModelStep.Retries.lift.carried(Count.of(retries)),
          ModelStep.Chars(2000),
          retry = ModelStep.Retry(ModelStep.Chars(60000), ModelStep.Points(20))
        )
      ),
      clock
    )

  private def probe = ProbeInfo.Asked.Probe(ProbeInfo.Citekey("zzprobe1956_catalogue"), None)

  private def prompts(clients: Scripted): Vector[String] =
    clients.requests.flatMap(_.messages.collectFirst { case Message.User(text) => Message.Text.written(text) })

  test("an empty title and a null year are sent back with the problems; the second answer matches (ProbeRetrySuite)"):
    val clients = Scripted(Vector(empty, right))
    val result = controllers(clients, retries = 2).probe(probe).fold(problems => fail(problems.toString), identity)
    assertEquals(
      (result.attempts, result.problems, result.matchesRecord),
      (ProbeInfo.Count(2), Vector.empty, ProbeInfo.Matches.Matches)
    )
    assertEquals(result.usage.input, ProbeInfo.Tokens(200L), "both attempts are counted")
    val retry = prompts(clients)(1)
    assert(
      retry.contains("- title: it is empty — copy the source's exact title from get_source") &&
        retry.contains("- year is required"),
      retry
    )

  test("a model that never fills them: the probe reports the answer incomplete, never as matching (ProbeRetrySuite)"):
    val clients = Scripted(Vector(empty))
    val result = controllers(clients, retries = 2).probe(probe).fold(problems => fail(problems.toString), identity)
    assertEquals(result.attempts, ProbeInfo.Count(3))
    assertEquals(result.matchesRecord, ProbeInfo.Matches.Differs)
    assertEquals(result.problems.length, 2, result.problems)
    val shown = ProbeInfo.markdown(result).shown
    assert(
      shown.contains(
        "answer is **incomplete**: title: it is empty — copy the source's exact title from get_source; year is required"
      ),
      shown
    )

  test("law: the probe asks at most 1 + max-retries times, and stops at the first answer with no problem"):
    val random = Random(20261220L)
    (1 to 200).foreach { _ =>
      val retries = random.nextInt(6)
      val good = 1 + random.nextInt(retries + 3)
      val answers = Vector.fill(good - 1)(empty) :+ right
      val clients = Scripted(answers)
      val result = controllers(clients, retries).probe(probe).fold(problems => fail(problems.toString), identity)
      val expected = good.min(retries + 1)
      assertEquals(clients.requests.length, expected, s"retries $retries, good answer at $good")
      assertEquals(result.attempts, ProbeInfo.Count.lift.carried(Count.of(expected)))
      assertEquals(result.problems.isEmpty, good <= retries + 1)
    }

  test("doctor: each provider's own checks, the chained model's client and listing; a switched-off one warned"):
    val clients = Scripted(Vector(right))
    val online = controllers(clients, retries = 2).doctor(None).fold(problems => fail(problems.toString), identity)
    val local = online.providers.find(_.provider == DoctorInfo.Name("local")).getOrElse(fail("local"))
    assertEquals(local.used, DoctorInfo.Used.Used)
    assertEquals(local.models, Vector(ModelsInfo.Model("local:zzProbe")))
    assert(local.checks.exists(check => check.name == DoctorInfo.Name("base URL")), local.checks)
    assert(
      local.checks.exists(check =>
        check.name == DoctorInfo.Name("upstream local:zzProbe") && check.level == DoctorInfo.Level.Ok
      ),
      local.checks
    )
    assert(
      local.checks.exists(check =>
        check.name == DoctorInfo.Name("model local:zzProbe") && check.level == DoctorInfo.Level.Ok
      ),
      local.checks
    )
    assertEquals(local.upstream.length, 2)
    val codex = online.providers.find(_.provider == DoctorInfo.Name("codex")).getOrElse(fail("codex"))
    assertEquals((codex.state, codex.used), (DoctorInfo.State.SwitchedOff, DoctorInfo.Used.Unused))
    assertEquals(codex.checks.map(_.level), Vector(DoctorInfo.Level.Warn))
    val offline = controllers(clients, retries = 2)
      .doctor(Some(DoctorInfo.Offline(literal = true)))
      .fold(problems => fail(problems.toString), identity)
    val quiet = offline.providers.find(_.provider == DoctorInfo.Name("local")).getOrElse(fail("local"))
    assertEquals(quiet.upstream, Vector.empty)
    assert(quiet.checks.exists(_.detail == DoctorInfo.Detail("offline: not asked")), quiet.checks)
    assert(offline.checks.exists(check => check.level == DoctorInfo.Level.Warn), offline.checks)

  test("doctor: a provider a chain names but no plugin registers is one warning, and its chain is kept"):
    val clients = Scripted(Vector(right))
    val gone = defaults
      .modify(_.chains)
      .using(_.updated(AgentRole.Extractor, Chain.Spec.chain(Chain.Spec("zq-gone:m > local:zzProbe"))))
    val report = controllers(clients, retries = 2, gone)
      .doctor(Some(DoctorInfo.Offline(literal = true)))
      .fold(problems => fail(problems.toString), identity)
    assertEquals(
      report.checks.filter(_.name == DoctorInfo.Name("provider zq-gone")).map(_.level),
      Vector(DoctorInfo.Level.Warn)
    )
    assertEquals(report.providers.exists(_.provider == DoctorInfo.Name("zq-gone")), false)

object ProviderControllersSuite:
  object Count extends Newtype[Int, Pure]:
    def of(count: Int): T = carry(count)

  object Said extends Newtype[String, Pure]:
    def of(text: String): T = carry(text)

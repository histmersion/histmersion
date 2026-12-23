package com.histmersion
package domain.automation.agents

import domain.automation.models.{
  Answer,
  Budgets,
  Message,
  ModelClient,
  ModelClients,
  ModelRef,
  ModelStep,
  ModelTurn,
  PlanPool,
  Price,
  ReservingClient,
  ReservingClients,
  Spending,
  StepClient,
  ToolLoop,
  Usage
}
import domain.automation.workflows.Contributions
import domain.kernel.creator.Creator
import domain.kernel.entity.IdSource
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import kernel.{Newtype, Secret}
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import util.database.SharedMemory
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector
import util.runtime.Live

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.{Clock, Duration, Instant, ZoneOffset}
import java.util.{HexFormat, SplittableRandom}

import scala.caps.CapSet

final class RunModelsSuite extends FunSuite:
  private def stepErrors: RunSteps.Errors = new RunSteps.Errors:
    def failed(problems: Problems): StepAttempt.Error = StepAttempt.Error("the code step failed")
    def entries(problems: Problems): RunJobs.Entries =
      RunJobs.Entries("\"the code step failed\"")
    def unexpected(failure: Throwable): Problems = NonEmptyVector.one(Engine.Refused.Interrupted)
  private def failureDocuments: StepJournal.Failures = new StepJournal.Failures:
    def written(error: StepAttempt.Error): RunJobs.Entries = RunModelsSuite.Encoded.entries(writeToString(error))
    def read(document: RunJobs.Entries): Option[StepAttempt.Error] =
      try Some(readFromString[StepAttempt.Error](document.shown))
      catch case _: JsonReaderException => None
  private given Creator = Creator.unrecorded
  private val clock = Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneOffset.UTC)
  private def value[A](result: Either[Problems, A]): A = result.fold(problems => fail(problems.toString), identity)

  private val ref = ModelRef(ModelRef.Provider("local"), ModelRef.Model("fixture"))
  private val price = value(Price.Spec.prices(Price.Spec("fixture=0/0")))
  private def budgetSettings: ReservingClients.Settings = new ReservingClients.Settings:
    def spending: Either[Problems, Spending] = Right(
      Spending(
        Budgets(
          Budgets.Usd.lift.carried(Price.Usd.none),
          Budgets.Usd.lift.carried(Price.Usd.none),
          Budgets.PerRun(Budgets.Usd.lift.carried(Price.Usd.none), Usage.Tokens.none),
          ReservingClient.Weight.lift.carried(Price.Usd.none),
          Usage.Tokens.none
        ),
        Vector.empty,
        Vector.empty,
        price,
        PlanPool.Logins.plans
      )
    )

  private val answer = new Answer[Int]:
    def shape: Answer.Shape = Answer.Shape(Answer.Schema("{\"type\":\"integer\"}"), None)
    def decode(text: Message.Text): Either[Answer.Decoding, Int] =
      Either.cond(text == Message.Text("7"), 7, Answer.Decoding.NotSchema)

  private val codec = new RunSteps.Codec[Int]:
    def read(output: Checkpoint.Output): Either[RunSteps.Feedback, Int] =
      Either.cond(output == Checkpoint.Output("7"), 7, RunSteps.Feedback("expected seven"))
    def write(value: Int): Checkpoint.Output = Checkpoint.Output("7")

  test("a real model bracket checkpoints retries and trace, lends reads, revokes, and replays without a call"):
    val spending: ReservingClients.Settings = budgetSettings
    val memory = SharedMemory()
    val leases = LeaseService.InMemory(memory.cell(Map.empty), clock)
    val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("holder:1"), Lease.Ttl(300L)))
    val runs = RunService.InMemory(
      RunJobs.InMemory(memory.cell(Map.empty)),
      leases,
      clock,
      IdSource.counting(clock.instant()),
      RunDocuments(
        Live.fixed(
          RunService.DocumentLimits(
            RunService.IntegerDigits(1000),
            RunService.FractionalDigits(100),
            RunService.DocumentBytes(10000)
          )
        )
      )
    )
    val queued = value(
      runs.start(
        lease,
        RunService.Request(
          RunJobs.Pipeline("scripted"),
          RunJobs.Target("fixture"),
          RunJobs.Document("{}"),
          RunJobs.Dry.Yes
        )
      )
    )
    val running = value(runs.transition(lease, queued.row.id, expected = RunState.Queued, to = RunState.Running))
    val journal = StepJournal.InMemory(memory.cell(Vector.empty), runs, failures = failureDocuments, leases = leases)
    val asked = memory.cell(Vector.empty[ModelTurn.Request])
    val validations = memory.cell(0)
    val clients = new ModelClients:
      def client(model: ModelRef): Either[Problems, ModelClient] = Right(new ModelClient:
        def ref: ModelRef = model
        def features: Set[ModelClient.Feature] = Set.empty
        def turn(request: ModelTurn.Request): Either[Problems, ModelTurn] =
          val seen = asked.updateAndGet(_ :+ request)
          Right(
            ModelTurn(
              Some(if seen.size == 1 then Message.Text("bad") else Message.Text("7")),
              Vector.empty,
              ModelTurn.Stop.EndTurn,
              Some(
                Usage(Usage.Tokens(101L), Usage.Tokens(17L), Usage.Tokens(23L), Usage.Tokens(31L), Usage.Tokens.none)
              ),
              ModelTurn.ServedBy("served")
            )
          ))
      def providers: Either[Problems, Vector[ModelClients.Provider]] = Right(Vector.empty)
      def models(provider: ModelRef.Provider): Either[Problems, Vector[ModelRef]] = Right(Vector.empty)
      def doctor(model: ModelRef, reach: ModelClients.Reach): Either[Problems, ModelClients.Doctor] =
        Right(ModelClients.Doctor(model, Vector.empty, Vector.empty))
    val random = SplittableRandom(7L)
    val replay = SplittableRandom(7L)
    val tokens = RunTokens(clock, random, memory.cell(Vector.empty))
    val issued = memory.cell(Vector.empty[RunToken.Offered])
    val whole = new RunModels.Whole:
      def request(
          definition: AgentDefinition.Name,
          known: Vector[ToolName],
          offered: Vector[ToolName],
          token: Secret[RunToken.Text]
      ): ModelStep =
        val expected =
          RunToken.Text.drawn("hmrt_" + Vector.fill(4)(HexFormat.of().toHexDigits(replay.nextLong())).mkString)
        assert(token.verifies(expected)(_ == _))
        val bearer = RunToken.Offered.bearer(expected)
        assertEquals(
          tokens.admitted(bearer, RunToken.Path.Shared).map(_.reads),
          Right(Set(AgentTool.Contribution.Read.Library))
        )
        val _ = issued.updateAndGet(_ :+ bearer)
        ModelStep(None, known, Vector.empty, None, None)
    val authorizer = Authorizer(new Authorizer.Policy:
      def permits(principal: Principal): Set[Grant.Name] = Set(Grant.LibraryRead.name))
    val contributed =
      Contributions[CapSet^{}](Vector.empty, Vector.empty, Vector.empty, Vector.empty, Vector.empty, Vector.empty)
    val selection = RunSelection.single
    def models: RunModels[CapSet^{}]^{clients, spending, whole, selection} =
      val steps =
        new RunSteps(
          running,
          lease,
          runs,
          journal,
          leases,
          clock,
          memory.cell(Checkpoint.Seq.first),
          errors = stepErrors
        )
      RunModels(
        running,
        steps,
        Principal.Local,
        contributed,
        authorizer,
        StepTokens(tokens, authorizer, RunToken.Grace.of(Duration.ofSeconds(60))),
        clients,
        spending,
        whole,
        limits = Live.fixed(RunModelsSuite.limits),
        selection = selection
      )
    val question = ToolLoop.Step(
      ToolLoop.System("SYSTEM"),
      Message.Text("answer seven"),
      Vector.empty,
      answer,
      ToolLoop.Iteration(3),
      ToolLoop.MaxTokens(512)
    )
    def execute: Either[RunSteps.Halt, Int] = models.model(
      AgentDefinition.EnrichFindings,
      Checkpoint.Name("model"),
      ref,
      question,
      codec,
      StepState.MaxRetries(2),
      Duration.ofSeconds(30),
      Vector.empty
    ) { answer =>
      if validations.updateAndGet(_ + 1) == 1 then Left(RunSteps.Feedback("the decoded answer needs a correction"))
      else Right(answer)
    }
    assertEquals(execute, Right(7))
    assertEquals(execute, Right(7))
    assertEquals(asked.get().size, 3)
    assertEquals(validations.get(), 2)
    val attempts = value(journal.attempts(running.row.id))
    assertEquals(attempts.map(_.checkpoint.state), Vector(StepState.Failed, StepState.Failed, StepState.Done))
    assertEquals(
      attempts.map(_.checkpoint.output),
      Vector(Checkpoint.Output("null"), Checkpoint.Output("7"), Checkpoint.Output("7"))
    )
    assertEquals(attempts.map(_.actualModel), Vector.fill(3)(Some(ModelRef.Wire("served"))))
    assertEquals(attempts.map(_.firstCallTokens), Vector.fill(3)(Some(Usage.Tokens(101L))))
    assertEquals(
      attempts.map(_.promptHash),
      Vector.fill(3)(Some(StepAttempt.PromptHash("d621c1a7169f2ca51bc8674da52e9572178a66a1dde88da24da78fe4951703f9")))
    )
    assert(attempts.forall(_.trace.size == 2))
    assert(
      attempts.forall(
        _.trace
          .filter(_.role == StepAttempt.Message.Role("assistant"))
          .forall(_.latency.contains(StepAttempt.Message.Latency(0)))
      )
    )
    val retry = asked.get()(1).messages.collect { case Message.User(text) => text }
    assert(retry.exists(_.shown.contains("rejected by validation")))
    assert(retry.exists(_.shown.contains("<previous-answer>\nbad\n</previous-answer>")))
    val amended = asked.get()(2).messages.collect { case Message.User(text) => text }
    assert(amended.exists(_.shown.contains("<previous-answer>\n7\n</previous-answer>")))
    assert(amended.exists(_.shown.contains("Do not repeat your lookups")))
    assert(asked.get()(2).messages.exists {
      case Message.User(text) => text.shown.contains("the decoded answer needs a correction")
      case Message.Assistant(_, _) | Message.ToolResult(_, _, _) => false
    })
    issued.get().foreach(bearer => assert(tokens.admitted(bearer, RunToken.Path.Shared).isLeft))
    val program = new RunProgram:
      def pipeline: RunJobs.Pipeline = RunJobs.Pipeline("scripted")
      def version: RunJobs.Version = RunJobs.Version(1)
      def run(record: RunService.Record, steps: RunSteps, models: RunProgram.Models^)(using
          Creator
      ): Either[RunSteps.Halt, Unit] =
        models
          .model(
            AgentDefinition.EnrichFindings,
            Checkpoint.Name("model"),
            ref,
            question,
            codec,
            StepState.MaxRetries(2),
            Duration.ofSeconds(30),
            Vector.empty
          )(Right(_))
          .map(result => assertEquals(result, 7))
    val principals = new RunPrograms.Principals:
      def starter(record: RunService.Record): Either[Problems, Principal] = Right(Principal.Local)
    val selected = new RunPrograms.Clients:
      def forRun(record: RunService.Record): Either[Problems, ModelClients] = Right(clients)
    val programs = RunPrograms(
      Vector(program),
      principals,
      contributed,
      authorizer,
      StepTokens(tokens, authorizer, RunToken.Grace.of(Duration.ofSeconds(60))),
      selected,
      spending,
      whole,
      limits = Live.fixed(RunModelsSuite.limits),
      selection = RunSelection.single,
      admission = RunAdmission.open
    )
    val errors = new RunErrors:
      def failed(problems: Problems): StepAttempt.Error = StepAttempt.Error("the code step failed")
      def entries(problems: Problems): RunJobs.Entries =
        RunJobs.Entries("\"the code step failed\"")
      def unexpected(failure: Throwable): Problems = throw failure
      def interrupted: RunJobs.Entries =
        RunJobs.Entries("""[{"group":"Run","case":"Interrupted","data":{},"text":"interrupted by a restart"}]""")
      def halted(halt: RunSteps.Halt): RunJobs.Entries =
        val _ = halt
        fail("the scripted model produced an unexpected halt")
    val supervision = Live.fixed(
      RunWatchdog.Settings(
        stall = Duration.ofDays(1),
        resume = Duration.ofMinutes(1),
        maximum = RunWatchdog.Maximum(3),
        heartbeat = Duration.ofSeconds(30),
        interruptedResume = Duration.ofMinutes(1)
      )
    )
    val engine = Engine(runs, journal, leases, programs, clock, memory, errors, supervision)
    val _ = value(runs.transition(lease, running.row.id, expected = RunState.Running, to = RunState.Paused))
    val _ = value(runs.transition(lease, running.row.id, expected = RunState.Paused, to = RunState.Queued))
    assertEquals(value(engine.execute(lease, running.row.id)).state, RunState.Done)
    assertEquals(asked.get().size, 3)
    assertEquals(value(journal.attempts(running.row.id)), attempts)
    val changed = running.modify(_.row.specification.version).setTo(Some(RunJobs.Version(2)))
    val guarded =
      new RunSteps(changed, lease, runs, journal, leases, clock, memory.cell(Checkpoint.Seq.first), stepErrors)
    assertEquals(
      programs.run(changed, guarded),
      Left(
        RunSteps.Halt.Fail(
          NonEmptyVector.one(
            RunPrograms.Refused
              .PipelineChanged(running.row.id, stored = RunJobs.Version(2), current = RunJobs.Version(1))
          )
        )
      )
    )
    assertEquals(asked.get().size, 3)
    assertEquals(value(journal.attempts(running.row.id)), attempts)
    val newlyQueued = value(
      engine.start(
        lease,
        RunService.Request(
          RunJobs.Pipeline("scripted"),
          RunJobs.Target("versioned"),
          RunJobs.Document("{}"),
          RunJobs.Dry.No
        )
      )
    )
    assertEquals(newlyQueued.row.specification.version, Some(RunJobs.Version(1)))

  test("provider failures and runtime stops record usage and trace, pause, and revoke the token"):
    Vector(None, Some(ModelStep.Finish.Failed(ToolLoop.Reason("runtime failed"))), Some(ModelStep.Finish.BudgetLimit))
      .foreach { finish =>
        val memory = SharedMemory()
        val leases = LeaseService.InMemory(memory.cell(Map.empty), clock)
        val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("provider:1"), Lease.Ttl(300L)))
        val runs = RunService.InMemory(
          RunJobs.InMemory(memory.cell(Map.empty)),
          leases,
          clock,
          IdSource.counting(clock.instant()),
          RunDocuments(
            Live.fixed(
              RunService.DocumentLimits(
                RunService.IntegerDigits(1000),
                RunService.FractionalDigits(100),
                RunService.DocumentBytes(10000)
              )
            )
          )
        )
        val queued = value(
          runs.start(
            lease,
            RunService.Request(
              RunJobs.Pipeline("scripted"),
              RunJobs.Target("provider"),
              RunJobs.Document("{}"),
              RunJobs.Dry.No
            )
          )
        )
        val running = value(runs.transition(lease, queued.row.id, expected = RunState.Queued, to = RunState.Running))
        val journal =
          StepJournal.InMemory(memory.cell(Vector.empty), runs, failures = failureDocuments, leases = leases)
        val steps =
          new RunSteps(running, lease, runs, journal, leases, clock, memory.cell(Checkpoint.Seq.first), stepErrors)
        val asked = memory.cell(0)
        val original = NonEmptyVector.one(ModelClients.Problem.Limited(ref, None))
        val used = Usage(
          input = Usage.Tokens(20L),
          output = Usage.Tokens(5L),
          cacheRead = Usage.Tokens.none,
          cacheWrite = Usage.Tokens.none,
          reasoning = Usage.Tokens.none
        )
        val clients = new ModelClients:
          def client(model: ModelRef): Either[Problems, ModelClient] = finish match
            case Some(stopped) =>
              Right(new StepClient:
                def ref: ModelRef = model
                def features: Set[ModelClient.Feature] = Set.empty
                def turn(request: ModelTurn.Request): Either[Problems, ModelTurn] = Left(original)
                def step(request: ModelStep.Request): Either[Problems, ModelStep.Ran] =
                  val _ = asked.updateAndGet(_ + 1)
                  val call = Message.Call(Message.Call.Id("one"), ToolName("missing"), Message.Call.Input("{}"))
                  Right(
                    ModelStep.Ran(
                      Vector(
                        Message.Assistant(Message.Text.empty, Vector(call)),
                        Message.ToolResult(call.id, call.tool, Message.Text("Tool not found: missing"))
                      ),
                      answer = Some(Message.Text("7")),
                      said = None,
                      finish = stopped,
                      turns = ToolLoop.Iteration(1),
                      calls = Vector(ToolLoop.Call(ModelTurn.ServedBy("served"), used)),
                      usage = used
                    )
                  ))
            case None =>
              Right(new ModelClient {
                def ref: ModelRef = model
                def features: Set[ModelClient.Feature] = Set(ModelClient.Feature.Tools)
                def turn(request: ModelTurn.Request): Either[Problems, ModelTurn] =
                  if asked.updateAndGet(_ + 1) == 1 then
                    Right(
                      ModelTurn(
                        Some(Message.Text.empty),
                        Vector(Message.Call(Message.Call.Id("one"), ToolName("missing"), Message.Call.Input("{}"))),
                        ModelTurn.Stop.ToolUse,
                        Some(used),
                        ModelTurn.ServedBy("served")
                      )
                    )
                  else Left(original)
              })
          def providers: Either[Problems, Vector[ModelClients.Provider]] = Right(Vector.empty)
          def models(provider: ModelRef.Provider): Either[Problems, Vector[ModelRef]] = Right(Vector.empty)
          def doctor(model: ModelRef, reach: ModelClients.Reach): Either[Problems, ModelClients.Doctor] =
            Right(ModelClients.Doctor(model, Vector.empty, Vector.empty))
        val tokens = RunTokens(clock, SplittableRandom(7L), memory.cell(Vector.empty))
        val authorizer = Authorizer(new Authorizer.Policy:
          def permits(principal: Principal): Set[Grant.Name] = Set(Grant.LibraryRead.name))
        val whole = new RunModels.Whole:
          def request(
              definition: AgentDefinition.Name,
              known: Vector[ToolName],
              offered: Vector[ToolName],
              token: Secret[RunToken.Text]
          ): ModelStep = ModelStep(None, known, Vector.empty, None, None)
        val contributed =
          Contributions[CapSet^{}](Vector.empty, Vector.empty, Vector.empty, Vector.empty, Vector.empty, Vector.empty)
        val models = RunModels(
          running,
          steps,
          Principal.Local,
          contributed,
          authorizer,
          StepTokens(tokens, authorizer, RunToken.Grace.of(Duration.ofSeconds(60))),
          clients,
          budgetSettings,
          whole,
          limits = Live.fixed(RunModelsSuite.limits),
          selection = RunSelection.single
        )
        val question = ToolLoop.Step(
          ToolLoop.System("SYSTEM"),
          Message.Text("answer seven"),
          Vector.empty,
          answer,
          ToolLoop.Iteration(3),
          ToolLoop.MaxTokens(512)
        )
        val result = models.model(
          AgentDefinition.EnrichFindings,
          Checkpoint.Name("model"),
          ref,
          question,
          codec,
          StepState.MaxRetries(2),
          Duration.ofSeconds(30),
          Vector.empty
        )(Right(_))
        finish match
          case None          => assertEquals(result, Left(RunSteps.Halt.Pause(original)))
          case Some(stopped) =>
            val reason = stopped match
              case ModelStep.Finish.Failed(reason)                        => reason
              case ModelStep.Finish.BudgetLimit                           => ToolLoop.Reason("budget limit")
              case ModelStep.Finish.Answered | ModelStep.Finish.TurnLimit => fail("expected a runtime stop")
            assertEquals(
              result,
              Left(
                RunSteps.Halt.Pause(
                  NonEmptyVector.one(
                    ToolLoop.Problem.Undecoded(
                      Answer.Decoding.NotSchema,
                      Some(ToolLoop.Finish.Forced(reason)),
                      Some(Message.Text("7"))
                    )
                  )
                )
              )
            )
        assertEquals(asked.get(), if finish.isDefined then 1 else 2)
        val attempts = value(journal.attempts(running.row.id))
        assertEquals(attempts.size, 1)
        assertEquals(attempts.head.checkpoint.state, StepState.Failed)
        assertEquals(attempts.head.usage, used)
        assertEquals(attempts.head.actualModel, Some(ModelRef.Wire("served")))
        assertEquals(attempts.head.turns, Some(StepAttempt.Turns(1)))
        assertEquals(
          attempts.head.trace.map(_.role),
          Vector(
            StepAttempt.Message.Role("user"),
            StepAttempt.Message.Role("assistant"),
            StepAttempt.Message.Role("tool-call"),
            StepAttempt.Message.Role("tool")
          )
        )
        assertEquals(attempts.head.checkpoint.output, Checkpoint.Output("null"))
        val assistant = attempts.head.trace
          .find(_.role == StepAttempt.Message.Role("assistant"))
          .getOrElse(fail("the provider's empty assistant message was lost"))
        assertEquals(assistant.content, None)
        assertEquals(assistant.latency, Some(StepAttempt.Message.Latency(0)))
        assert(attempts.head.errorEntries.isDefined)
        val replay = SplittableRandom(7L)
        val text = RunToken.Text.drawn("hmrt_" + Vector.fill(4)(HexFormat.of().toHexDigits(replay.nextLong())).mkString)
        assert(tokens.admitted(RunToken.Offered.bearer(text), RunToken.Path.Shared).isLeft)
      }

object RunModelsSuite:
  private def limits: ModelStep.Limits = ModelStep.Limits(
    ToolLoop.Iteration(3),
    ToolLoop.MaxTokens(512),
    ModelStep.Retries(2),
    ModelStep.Chars(2000),
    ModelStep.Retry(ModelStep.Chars(60000), ModelStep.Points(20))
  )
  private object Encoded extends Newtype[String, Pure]:
    def entries(text: String): RunJobs.Entries = RunJobs.Entries.lift.carried(carry(text))

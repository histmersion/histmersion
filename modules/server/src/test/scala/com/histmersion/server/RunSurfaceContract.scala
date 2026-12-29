package com.histmersion
package server

import api.automation.agents.{RunInfo, RunOperations, RunOptions as WireOptions}
import api.automation.models.ProbeInfo
import api.kernel.operation.Command
import cli.kernel.{Fields, FileAccess, Invocation}
import domain.automation.agents.{
  Checkpoint,
  Lease,
  OutputComparison,
  RunControllers,
  RunHandlers,
  RunRead,
  RunState,
  RunSteps,
  RunSupervisor,
  Scratch,
  StepAttempt,
  StepState,
  ToolName
}
import domain.automation.models.{Budgets, ModelRef, Price, Usage}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.paging.Paging
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import kernel.Newtype
import kernel.boundary.config.NewtypeConfig.given
import kernel.boundary.text.Show.shown
import operations.registry.{Mcp, Tool}
import util.jobs.RunJobs
import util.runtime.{Live, Scope}
import util.settings.Access

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.optics.syntax.*
import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import org.ekrich.config.ConfigFactory
import sttp.client4.{basicRequest, DefaultSyncBackend, UriContext}
import sttp.tapir.server.netty.sync.NettySyncServer

abstract class RunSurfaceContract extends RunControlContract:
  private given Creator = Creator.unrecorded
  private def value[A](result: Either[Problems, A]): A = result.fold(problems => fail(problems.toString), identity)

  private def asked(target: RunInfo.Target): RunInfo.Start = RunInfo.Start(
    RunInfo.Pipeline("scripted"),
    target,
    Some(RunInfo.Document("{\"z\":1,\"a\":2}")),
    Some(RunInfo.Dry(literal = true)),
    None,
    None,
    None,
    None,
    Some(RunInfo.Goal("history")),
    None,
    None,
    None,
    fix = None,
    rounds = None,
    title = None,
    kind = None,
    query = None,
    topics = None,
    tags = None,
    modelFor = None
  )

  final private class Held(held: Lease) extends RunSupervisor:
    def lease: Option[Lease] = Some(held)
    def start()(using Scope): Either[Problems, Unit] = Right(())
    def awaken(): Unit = ()
    def quiesced[A](work: => Either[Problems, A]): Either[Problems, A] = work
    def close(): Either[Problems, Unit] = Right(())

  private def reading: Live[RunRead.Settings] = Live.fixed(
    RunRead.Settings(
      page = Paging.Size(20),
      most = Paging.Size(500),
      facets = Paging.Size(40)
    )
  )

  private def defaults: RunControllers.Defaults =
    val usd = ConfigReader[Budgets.Usd]
      .from(ConfigFactory.parseString("amount = 2").getValue("amount"))
      .fold(reason => fail(reason.toString), identity)
    new RunControllers.Defaults:
      def defaults(pipeline: RunJobs.Pipeline): Either[Problems, Budgets.PerRun] =
        Right(Budgets.PerRun(usd, Usage.Tokens(9000L)))

  test("run REST admission returns before execution and controls preserve attribution, budgets and dry-run intent"):
    withJournal { (runs, leases, journal, clock) =>
      val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("surface:1"), Lease.Ttl(300L)))
      val fixture = RunSupervisorFixture(runs, leases, journal, clock)
      val holder: RunSupervisor = Held(lease)
      val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
      val composition =
        TestComposition("histmersion.server.port = 8000", Vector(loopback), TestComposition.owner).composition
      val controller = RunControllers(
        runs,
        journal,
        fixture.engine,
        holder,
        defaults,
        Live.fixed(Scratch.Limits(Scratch.Digits(1000), Scratch.Bytes(10000))),
        reading,
        clock
      )
      val handlers = RunHandlers(Some(controller), composition.authorizer)
      val endpoints = composition.registry.rest(RunOperations, handlers)
      val options = composition.options
      Scope.supervised {
        val binding = summon[Scope].lending(
          NettySyncServer(options).host("127.0.0.1").port(0).addEndpoints(endpoints.toList).start()
        )
        val backend = DefaultSyncBackend()
        try
          val started = basicRequest
            .post(uri"http://127.0.0.1:${binding.port}/api/agents/runs")
            .contentType("application/json")
            .body(writeToString(asked(RunInfo.Target("replacement"))))
            .send(backend)
          assertEquals(started.code.code, 200, started.body.toString)
          val queued = readFromString[RunInfo](started.body.fold(identity, identity))
          assertEquals(queued.status, RunInfo.Status("queued"))
          assertEquals(fixture.calls.get(), Vector.empty)
          assertEquals(queued.params, RunInfo.Document("{\"a\": 2, \"z\": 1}"))
          assertEquals(queued.context.budgetTokens, Some(RunInfo.BudgetTokens(9000L)))
          val stored = value(runs.found(Id.lift[RunJobs.Row].carried(queued.id)))
          assertEquals(stored.row.starter, Some(Principal.Local))
          val paused = basicRequest
            .post(uri"http://127.0.0.1:${binding.port}/api/agents/runs/${queued.id.shown}/pause")
            .send(backend)
          assertEquals(paused.code.code, 200, paused.body.toString)
          assertEquals(readFromString[RunInfo](paused.body.fold(identity, identity)).status, RunInfo.Status("paused"))
          val resumed = basicRequest
            .post(uri"http://127.0.0.1:${binding.port}/api/agents/runs/${queued.id.shown}/resume")
            .contentType("application/json")
            .body("{\"budgetTokens\":7000}")
            .send(backend)
          assertEquals(resumed.code.code, 200, resumed.body.toString)
          assertEquals(
            readFromString[RunInfo](resumed.body.fold(identity, identity)).context.budgetTokens,
            Some(RunInfo.BudgetTokens(7000L))
          )
          val done = value(fixture.engine.execute(lease, stored.row.id))
          val shown =
            basicRequest.get(uri"http://127.0.0.1:${binding.port}/api/agents/runs/${queued.id.shown}").send(backend)
          assertEquals(shown.code.code, 200, shown.body.toString)
          val detail = readFromString[RunInfo.Detail](shown.body.fold(identity, identity))
          assertEquals(detail.run.status, RunInfo.Status("done"))
          assertEquals(detail.run.dryRun, RunInfo.Dry(literal = true))
          assertEquals(detail.run.creator, queued.creator)
          assertEquals(done.row.starter, stored.row.starter)
          val terminal = basicRequest
            .post(uri"http://127.0.0.1:${binding.port}/api/agents/runs/${queued.id.shown}/cancel")
            .send(backend)
          assertEquals(terminal.code.code, 409, terminal.body.toString)
          val malformed = basicRequest
            .post(uri"http://127.0.0.1:${binding.port}/api/agents/runs")
            .contentType("application/json")
            .body("{\"pipeline\":\"scripted\",\"target\":\"replacement\",\"typo\":true}")
            .send(backend)
          assertEquals(malformed.code.code, 400)
          assert(malformed.body.fold(identity, identity).contains("typo"))
          val negative = basicRequest
            .post(uri"http://127.0.0.1:${binding.port}/api/agents/runs")
            .contentType("application/json")
            .body("{\"pipeline\":\"scripted\",\"target\":\"replacement\",\"budgetTokens\":-1}")
            .send(backend)
          assertEquals(negative.code.code, 400)
          val listed = basicRequest
            .get(
              uri"http://127.0.0.1:${binding.port}/api/agents/runs?status=queued&status=done&since=1h&until=2026-12-20"
            )
            .send(backend)
          assertEquals(listed.code.code, 200, listed.body.toString)
          val page = readFromString[RunInfo.Listed](listed.body.fold(identity, identity))
          assertEquals(page.runs.map(_.id), Vector(queued.id))
          assertEquals(page.page.total, RunInfo.Count(1))
          assertEquals(page.page.states, Vector(RunInfo.StateCount(RunInfo.Status("done"), RunInfo.Count(1))))
          Vector(
            Vector("since" -> "not-a-time"),
            Vector("since" -> "2026-12-21", "until" -> "2026-12-20"),
            Vector("origin" -> "typo"),
            Vector("status" -> "typo"),
            Vector("pipeline" -> "typo")
          ).foreach { parameters =>
            val refused = basicRequest
              .get(uri"http://127.0.0.1:${binding.port}/api/agents/runs".addParams(parameters*))
              .send(backend)
            assertEquals(refused.code.code, 400, refused.body.toString)
          }
          assertEquals(value(runs.listed).size, 1)
        finally backend.close()
      }
    }

  test("CLI workflow options persist through admission and refuse duplicate roles and oversized merged documents"):
    withJournal { (runs, leases, journal, clock) =>
      val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("surface-options:1"), Lease.Ttl(300L)))
      val fixture = RunSupervisorFixture(runs, leases, journal, clock)
      val controller = RunControllers(
        runs,
        journal,
        fixture.engine,
        Held(lease),
        defaults,
        Live.fixed(Scratch.Limits(Scratch.Digits(1000), Scratch.Bytes(1500))),
        reading,
        clock
      )
      val invocation = Invocation
        .of(
          Command.Listing(Vector(RunOperations.command(RunOperations.Start))),
          Vector(
            "agent",
            "run",
            "scripted",
            "--target",
            "replacement",
            "--params",
            """{"hint":7,"notes":["retained"],"rounds":1}""",
            "--fix",
            "--rounds",
            "3",
            "--title",
            " New title ",
            "--kind",
            " OVERVIEW ",
            "--query",
            " tin ",
            "--topics",
            "history, history, ",
            "--tags",
            "tin, tin",
            "--model-for",
            " EXTRACTOR = local:first > local:second ",
            "--model-for",
            "planner=local:third",
            "--dry-run"
          )
        )
        .fold(problems => fail(problems.toString), identity)
      val projected = Fields.projected(invocation, FileAccess.unavailable).fold(fail(_), identity)
      assertEquals(projected.query, Vector.empty)
      val input = readFromString[RunInfo.Start](projected.body.getOrElse(fail("no body")))
      val queued = value(controller.start(input, Principal.Local))
      val saved = value(runs.found(Id.lift[RunJobs.Row].carried(queued.id)))
      val params = readFromString[WireOptions](saved.row.params.shown)
      assertEquals(params.fix, Some(WireOptions.Switch(literal = true)))
      assertEquals(params.rounds, Some(RunInfo.Count(3)))
      assertEquals(params.title, Some(RunInfo.Text("New title")))
      assertEquals(params.kind, Some(RunInfo.Text("overview")))
      assertEquals(params.query, Some(RunInfo.Text("tin")))
      assertEquals(params.topics, Some(Vector(RunInfo.Text("history"))))
      assertEquals(params.tags, Some(Vector(RunInfo.Text("tin"))))
      assertEquals(params.hint, Some(WireOptions.Hint(7L)))
      assertEquals(params.notes, Some(Vector(RunInfo.Text("retained"))))
      assertEquals(
        params.modelFor,
        Some(
          Vector(
            WireOptions.Model(RunInfo.Role("extractor"), RunInfo.Model("local:first > local:second")),
            WireOptions.Model(RunInfo.Role("planner"), RunInfo.Model("local:third"))
          )
        )
      )
      assertEquals(saved.row.dry, RunJobs.Dry.Yes)
      assertEquals(saved.row.starter, Some(Principal.Local))
      val repeated = input
        .modify(_.modelFor)
        .setTo(
          Some(
            Vector(
              WireOptions.Model(RunInfo.Role("EXTRACTOR"), RunInfo.Model("local:first")),
              WireOptions.Model(RunInfo.Role(" extractor "), RunInfo.Model("local:second"))
            )
          )
        )
      assert(controller.start(repeated, Principal.Local).isLeft)
      val tooLarge = readFromString[RunInfo.Start](
        s"""{"pipeline":"scripted","target":"replacement","title":"${"x" * 2000}"}"""
      )
      assert(controller.start(tooLarge, Principal.Local).isLeft)
      assertEquals(value(runs.listed).map(_.row.id), Vector(saved.row.id))
      assertEquals(fixture.calls.get(), Vector.empty)
    }

  test("run counts agree with the listing's state counts without reading the runs"):
    withJournal { (runs, leases, journal, clock) =>
      val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("surface-counts:1"), Lease.Ttl(300L)))
      val fixture = RunSupervisorFixture(runs, leases, journal, clock)
      val controller = RunControllers(
        runs,
        journal,
        fixture.engine,
        Held(lease),
        defaults,
        Live.fixed(Scratch.Limits(Scratch.Digits(1000), Scratch.Bytes(10000))),
        reading,
        clock
      )
      val first = value(runs.start(lease, RunSupervisorFixture.request(RunJobs.Target("one"))))
      val _ = value(runs.start(lease, RunSupervisorFixture.request(RunJobs.Target("two"))))
      val _ = value(runs.start(lease, RunSupervisorFixture.request(RunJobs.Target("three"))))
      val _ = value(runs.transition(lease, first.row.id, expected = RunState.Queued, to = RunState.Running))
      val moving = Vector(RunInfo.Status("queued"), RunInfo.Status("running"))
      val counted = value(controller.counts(moving))
      assertEquals(counted.total, RunInfo.Count(3))
      assertEquals(
        counted.states,
        Vector(
          RunInfo.StateCount(RunInfo.Status("queued"), RunInfo.Count(2)),
          RunInfo.StateCount(RunInfo.Status("running"), RunInfo.Count(1))
        )
      )
      val listed = value(controller.listed(RunInfo.ListQuery.empty.modify(_.status).setTo(Some(moving))))
      assertEquals(listed.page.total, counted.total)
      assertEquals(value(controller.counts(Vector.empty)).total, RunInfo.Count(3))
      assert(controller.counts(Vector(RunInfo.Status("sleeping"))).isLeft)
    }

  test("run detail and comparison retain every failed and successful attempt, model, usage and ordered tool trace"):
    withJournal { (runs, leases, journal, clock) =>
      val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("surface-detail:1"), Lease.Ttl(300L)))
      val fixture = RunSupervisorFixture(runs, leases, journal, clock)
      val holder: RunSupervisor = Held(lease)
      val controller = RunControllers(
        runs,
        journal,
        fixture.engine,
        holder,
        defaults,
        Live.fixed(Scratch.Limits(Scratch.Digits(1000), Scratch.Bytes(10000))),
        reading,
        clock,
        Vector(RunSurfaceContract.StepsCounted)
      )
      val first = value(runs.start(lease, RunSupervisorFixture.request(RunJobs.Target("same"))))
      val running = value(runs.transition(lease, first.row.id, expected = RunState.Queued, to = RunState.Running))
      val at = RunJobs.Stamp.now(clock)
      val cost = Price.Usd.lift.carried(value(defaults.defaults(RunJobs.Pipeline("scripted"))).usd)
      val failed = StepAttempt(
        running.row.id,
        Checkpoint(
          Checkpoint.Seq.first,
          Checkpoint.Name("model"),
          StepState.Failed,
          Checkpoint.Output("{\"answer\":1}")
        ),
        StepState.Attempt(1),
        StepAttempt.Kind.Model,
        model = Some(ModelRef.Wire("fixture:configured")),
        actualModel = Some(ModelRef.Wire("fixture:reported")),
        Usage(
          input = Usage.Tokens(10L),
          output = Usage.Tokens(2L),
          cacheRead = Usage.Tokens(3L),
          cacheWrite = Usage.Tokens(1L),
          reasoning = Usage.Tokens.none
        ),
        cost,
        Some(StepAttempt.Error("required title")),
        started = at,
        finished = at,
        Some(Checkpoint.Output("[{\"what\":\"write\",\"payload\":{}}]")),
        Some(Usage.Tokens(10L)),
        Some(StepAttempt.Turns(2)),
        Vector(
          StepAttempt.Message(
            StepAttempt.Message.Number(2),
            StepAttempt.Message.Role("tool"),
            content = None,
            Some(ToolName("library_get")),
            input = Some(StepAttempt.Message.Text("{\"id\":\"Aé😀\"}")),
            result = Some(StepAttempt.Message.Text("found")),
            Some(StepAttempt.Message.Latency(7))
          ),
          StepAttempt.Message(
            StepAttempt.Message.Number(1),
            StepAttempt.Message.Role("user"),
            content = Some(StepAttempt.Message.Text("prompt")),
            None,
            input = None,
            result = None,
            None
          )
        )
      )
      val _ = value(journal.record(lease, failed))
      val completed = failed
        .modify(_.checkpoint.state)
        .setTo(StepState.Done)
        .modify(_.attempt)
        .setTo(StepState.Attempt(2))
        .modify(_.error)
        .setTo(None)
        .modify(_.promptHash)
        .setTo(Some(StepAttempt.PromptHash("d621c1a7169f2ca51bc8674da52e9572178a66a1dde88da24da78fe4951703f9")))
      val _ = value(journal.record(lease, completed))
      val firstId = RunInfo.Id.lift.carried(first.row.id)
      val detail = value(controller.show(firstId))
      assertEquals(detail.steps.map(_.attempt), Vector(RunInfo.Attempt(1), RunInfo.Attempt(2)))
      assertEquals(detail.steps.map(_.status), Vector(RunInfo.Status("failed"), RunInfo.Status("done")))
      assertEquals(detail.steps.head.error, Some(RunInfo.Error("required title")))
      assertEquals(
        detail.steps.head.errorEntries,
        Some(
          RunInfo.Document(
            """[{"case": "Unrecognised", "data": {"text": "required title"}, "text": "required title", "group": "Stored"}]"""
          )
        )
      )
      assertEquals(detail.steps.last.errorEntries, None)
      assert(RunInfo.detail(detail).shown.contains("\"case\": \"Unrecognised\""))
      assertEquals(detail.steps.head.actualModel, Some(RunInfo.Model("fixture:reported")))
      assertEquals(detail.steps.head.trace.map(_.n), Vector(RunInfo.Number(1), RunInfo.Number(2)))
      assertEquals(detail.steps.head.trace.last.tool, Some(RunInfo.Tool("library_get")))
      assertEquals(detail.steps.head.trace.last.input, Some(RunInfo.Text("{\"id\":\"Aé😀\"}")))
      assertEquals(detail.steps.head.firstCallTokens, Some(ProbeInfo.Tokens(10L)))
      assertEquals(detail.steps.head.turns, Some(RunInfo.Turns(2)))
      assertEquals(detail.steps.head.promptHash, None)
      assertEquals(
        detail.steps.last.promptHash,
        Some(RunInfo.PromptHash("d621c1a7169f2ca51bc8674da52e9572178a66a1dde88da24da78fe4951703f9"))
      )
      assert(
        RunInfo
          .detail(detail)
          .shown
          .contains("System prompt: `d621c1a7169f2ca51bc8674da52e9572178a66a1dde88da24da78fe4951703f9`")
      )
      assertEquals(detail.run.usage.input, ProbeInfo.Tokens(20L))
      assertEquals(detail.run.usage.cacheRead, ProbeInfo.Tokens(6L))
      assertEquals(detail.run.costUsd, ProbeInfo.Usd.lift.carried(cost + cost))
      val summary = value(journal.summaries(Vector(first.row.id))).getOrElse(first.row.id, fail("missing summary"))
      assertEquals(summary.models, Set(ModelRef.Wire("fixture:configured")))
      assertEquals(summary.cost, cost + cost)
      assertEquals(journal.summaries(Vector.empty), Right(Map.empty))
      assertEquals(value(controller.state(firstId)), detail.run)
      val second = value(runs.start(lease, RunSupervisorFixture.request(RunJobs.Target("same"))))
      val secondId = RunInfo.Id.lift.carried(second.row.id)
      val compared = value(controller.compare(Vector(secondId, firstId)))
      assertEquals(compared.runs.map(_.run.id), Vector(secondId, firstId))
      assertEquals(
        compared.outputs,
        Some(
          RunInfo.Compared(
            Vector(
              RunInfo.Compared
                .Row(
                  RunInfo.Compared.Label("model"),
                  Vector(RunInfo.Compared.Cell("—"), RunInfo.Compared.Cell("{\"answer\": 1}"))
                )
            ),
            Vector(RunInfo.Compared.Section(RunInfo.Compared.Label("steps"), Vector(RunInfo.Compared.Cell("2 run(s)"))))
          )
        )
      )
      assert(RunInfo.status(compared).shown.contains("| model | — | {\"answer\": 1} |"))
      assertEquals(
        value(
          controller.status(RunInfo.StatusQuery(Some(firstId), Some(Vector.empty), None, None, None, None))
        ).outputs,
        None
      )
      assertEquals(
        controller.status(RunInfo.StatusQuery(Some(firstId), None, None, None, None, None)).map(_.runs),
        controller.status(RunInfo.StatusQuery(Some(firstId), Some(Vector.empty), None, None, None, None)).map(_.runs)
      )
      assert(controller.compare(Vector(firstId, firstId)).isLeft)
      val other = value(runs.start(lease, RunSupervisorFixture.request(RunJobs.Target("other"))))
      assert(controller.compare(Vector(firstId, RunInfo.Id.lift.carried(other.row.id))).isLeft)
      assertEquals(
        value(controller.list(Some(RunInfo.Status("running,queued,running")), None, None)).map(_.id).toSet,
        Set(firstId, secondId, RunInfo.Id.lift.carried(other.row.id))
      )
      assert(controller.list(Some(RunInfo.Status("typo")), None, None).isLeft)
    }

  test("start_run and run_status use the same fenced handlers through the real MCP adapter"):
    withJournal { (runs, leases, journal, clock) =>
      val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("surface-mcp:1"), Lease.Ttl(300L)))
      val fixture = RunSupervisorFixture(runs, leases, journal, clock)
      val holder: RunSupervisor = Held(lease)
      val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
      val composition =
        TestComposition("histmersion.server.port = 8000", Vector(loopback), TestComposition.owner).composition
      val controller = RunControllers(
        runs,
        journal,
        fixture.engine,
        holder,
        defaults,
        Live.fixed(Scratch.Limits(Scratch.Digits(1000), Scratch.Bytes(10000))),
        reading,
        clock
      )
      val endpoints = composition.registry.rest(RunOperations, RunHandlers(Some(controller), composition.authorizer))
      val tools = composition.registry.tools(RunOperations, Tool.Rendering.of(RunOperations))
      assertEquals(tools.size, 3)
      val mcp = composition.registry.mcp(
        tools,
        endpoints,
        Mcp.About(name = "runs", version = "test", path = Vector("mcp")),
        () => composition.mcpLimits.current
      )
      val options = composition.options
      Scope.supervised {
        val binding = summon[Scope].lending(
          NettySyncServer(options).host("127.0.0.1").port(0).addEndpoints((endpoints :+ mcp).toList).start()
        )
        val backend = DefaultSyncBackend()
        try
          val started = basicRequest
            .post(uri"http://127.0.0.1:${binding.port}/mcp")
            .contentType("application/json")
            .body(
              """{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"start_run","arguments":{"body":{"pipeline":"scripted","target":"replacement"}}}}"""
            )
            .send(backend)
          assertEquals(started.code.code, 200, started.body.toString)
          val body = started.body.fold(identity, identity)
          assert(body.contains("queued"), body)
          assertEquals(value(runs.listed).size, 1)
          assertEquals(fixture.calls.get(), Vector.empty)
          val listed = basicRequest
            .post(uri"http://127.0.0.1:${binding.port}/mcp")
            .contentType("application/json")
            .body(
              """{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"run_status","arguments":{"body":{"compare":[],"pipeline":"scripted"}}}}"""
            )
            .send(backend)
          assertEquals(listed.code.code, 200, listed.body.toString)
          assert(listed.body.fold(identity, identity).contains("replacement"))
          val filtered = basicRequest
            .post(uri"http://127.0.0.1:${binding.port}/mcp")
            .contentType("application/json")
            .body(
              """{"jsonrpc":"2.0","id":4,"method":"tools/call","params":{"name":"run_status","arguments":{"body":{"compare":[],"filter":{"status":["queued"],"limit":1}}}}}"""
            )
            .send(backend)
          assert(filtered.body.fold(identity, identity).contains("1 of 1 run(s)"), filtered.body.toString)
          val malformed = basicRequest
            .post(uri"http://127.0.0.1:${binding.port}/mcp")
            .contentType("application/json")
            .body(
              """{"jsonrpc":"2.0","id":5,"method":"tools/call","params":{"name":"run_status","arguments":{"body":{"compare":[],"filter":{"typo":1}}}}}"""
            )
            .send(backend)
          assert(malformed.body.fold(identity, identity).contains("isError\":true"), malformed.body.toString)
          clock.advance(301L)
          val expired = basicRequest
            .post(uri"http://127.0.0.1:${binding.port}/mcp")
            .contentType("application/json")
            .body(
              """{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"start_run","arguments":{"body":{"pipeline":"scripted","target":"late"}}}}"""
            )
            .send(backend)
          assert(expired.body.fold(identity, identity).contains("isError\":true"), expired.body.toString)
          assertEquals(value(runs.listed).size, 1)
        finally backend.close()
      }
    }

object RunSurfaceContract:
  private object Shown extends Newtype[String, Pure]:
    def counted(runs: Int): T = carry(s"$runs run(s)")

  private object Raw extends RunSteps.Codec[Shown.T]:
    def read(output: Checkpoint.Output): Either[RunSteps.Feedback, Shown.T] = Right(Shown.lift.carried(output))
    def write(value: Shown.T): Checkpoint.Output = Checkpoint.Output.lift.carried(value)

  object StepsCounted extends OutputComparison:
    def pipeline: RunJobs.Pipeline = RunJobs.Pipeline("scripted")
    def compare(runs: Vector[OutputComparison.Run]): OutputComparison.Compared =
      OutputComparison.Compared(
        runs
          .flatMap(_.names)
          .distinct
          .map(name =>
            OutputComparison.Row(
              OutputComparison.Label.lift.carried(name),
              runs.map(run =>
                run.output(name, Raw).fold(OutputComparison.Cell("—"))(OutputComparison.Cell.lift.carried(_))
              )
            )
          ),
        Vector(
          OutputComparison.Section(
            OutputComparison.Label("steps"),
            Vector(OutputComparison.Cell.lift.carried(Shown.counted(runs.size)))
          )
        )
      )

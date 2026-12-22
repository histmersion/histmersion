package com.histmersion
package server

import api.automation.agents.{RunInfo, RunOperations}
import domain.automation.agents.{Lease, RunControllers, RunHandlers, RunSupervisor, Scratch}
import domain.automation.models.{Budgets, Usage}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import kernel.boundary.config.NewtypeConfig.given
import kernel.boundary.text.Show.shown
import operations.registry.{Mcp, Tool}
import util.jobs.RunJobs
import util.runtime.{Live, Scope}
import util.settings.Access

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.sconfigderivation.ConfigReader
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
    None
  )

  final private class Held(held: Lease) extends RunSupervisor:
    def lease: Option[Lease] = Some(held)
    def start()(using Scope): Either[Problems, Unit] = Right(())
    def awaken(): Unit = ()
    def quiesced[A](work: => Either[Problems, A]): Either[Problems, A] = work
    def close(): Either[Problems, Unit] = Right(())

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
        Live.fixed(Scratch.Limits(Scratch.Digits(1000), Scratch.Bytes(10000)))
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
          assertEquals(value(runs.listed).size, 1)
        finally backend.close()
      }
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
        Live.fixed(Scratch.Limits(Scratch.Digits(1000), Scratch.Bytes(10000)))
      )
      val endpoints = composition.registry.rest(RunOperations, RunHandlers(Some(controller), composition.authorizer))
      val tools = composition.registry.tools(RunOperations, Tool.Rendering.of(RunOperations))
      assertEquals(tools.size, 2)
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

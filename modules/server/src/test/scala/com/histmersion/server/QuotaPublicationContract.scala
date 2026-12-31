package com.histmersion
package server

import api.automation.models.{QuotaGuardInfo, QuotaGuardOperations}
import domain.automation.agents.{
  AgentDefinition,
  Checkpoint,
  Lease,
  RunService,
  RunState,
  RunSteps,
  RunToken,
  RunTokens
}
import domain.automation.models.{PlanFloors, PlanPool, PlanPoolService, PlanRefresh, QuotaGuardControllers}
import domain.automation.subjects.AgentRun
import domain.kernel.creator.Creator
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import kernel.Newtype
import operations.grant.Authorizer
import operations.registry.Gated
import util.database.{SharedState, SharedTransactor}
import util.jobs.RunJobs
import util.runtime.{Live, Scope}
import util.settings.Access

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend, UriContext}
import sttp.tapir.server.netty.sync.NettySyncServer

import java.time.Duration
import java.util.{HexFormat, SplittableRandom}

abstract class QuotaPublicationContract extends FunSuite:
  protected def withStorage[A](
      use: (RunStorage, PlanPoolService, SharedTransactor, LeaseServiceContract.Moving) => A
  ): A

  private given Creator = Creator.unrecorded
  private def value[A](result: Either[Problems, A]): A = result.fold(problems => fail(problems.toString), identity)
  private def settings: PlanRefresh.Settings =
    val floors = PlanFloors.Spec.floors(PlanFloors.Spec("five_hour=25")).getOrElse(fail("floors"))
    PlanRefresh.Settings(
      claude = PlanRefresh.PoolSettings(floors, PlanRefresh.Mode.Auto),
      chatgpt = PlanRefresh.PoolSettings(floors, PlanRefresh.Mode.Auto),
      default = PlanFloors.Floor(10),
      margin = PlanFloors.Floor(10),
      gap = PlanRefresh.Seconds(600L),
      poll = PlanRefresh.Seconds(60L),
      cooldown = PlanRefresh.Seconds(3600L)
    )

  private object Text extends Newtype[String, Pure]:
    def bearer: T =
      val random = SplittableRandom(7L)
      carry("Bearer hmrt_" + Vector.fill(4)(HexFormat.of().toHexDigits(random.nextLong())).mkString)
    def authorization: Gated.Authorization = Gated.Authorization.lift.carried(bearer)
    def written: String = unwrap(bearer)

  private def issued(storage: RunStorage, clock: LeaseServiceContract.Moving, ttl: Lease.Ttl): RunTokens =
    val lease = value(storage.leases.takeOver(Lease.Name.agents, Lease.Owner("quota:1"), ttl))
    val queued = value(
      storage.runs.start(
        lease,
        RunService.Request(
          RunJobs.Pipeline("scripted"),
          RunJobs.Target("quota"),
          RunJobs.Document("{}"),
          RunJobs.Dry.No
        )
      )
    )
    val running = value(
      storage.runs.transition(lease, queued.row.id, expected = RunState.Queued, to = RunState.Running)
    )
    val steps =
      RunSteps(
        running,
        lease,
        storage.runs,
        storage.journal,
        storage.leases,
        clock,
        SharedState(Checkpoint.Seq.first),
        errors = RunErrors(ServerAnswers(), RunServiceContract.ids(clock), RunErrors.Wording.none)
      )
    val tokens = RunTokens(clock, SplittableRandom(7L), SharedState(Vector.empty))
    val _ = tokens.scoped(
      AgentDefinition.ArticleFixer.name,
      AgentRun.Step(AgentRun.Id("quota"), AgentRun.Step.Name("model")),
      Set.empty,
      RunToken.Lifetime.of(Duration.ofSeconds(60)),
      steps.authority,
      RunToken.Tools.Definition
    )
    tokens

  test("the quota HTTP route publishes a live step report and rejects a replaced tenure without a human fallback"):
    withStorage { (storage, pools, shared, clock) =>
      val tokens = issued(storage, clock, Lease.Ttl(300L))
      val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("network"))
      val composition =
        TestComposition("histmersion.server.port = 8000", Vector(loopback), TestComposition.owner).composition
      val controller = QuotaGuardControllers(tokens, pools, Live.fixed(settings), shared, composition.authorizer, clock)
      val endpoint = composition.registry.gatedRest(QuotaGuardOperations, QuotaGuardOperations.Claude, controller)
      val options = composition.options
      Scope.supervised {
        val binding = summon[Scope].lending(
          NettySyncServer(options).host("127.0.0.1").port(0).addEndpoint(endpoint).start()
        )
        val backend = DefaultSyncBackend()
        try
          val request = basicRequest
            .post(uri"http://127.0.0.1:${binding.port}/api/agents/quota/claude")
            .header("Authorization", Text.written)
            .contentType("application/json")
            .body("{\"source\":\"mod\",\"rateLimits\":[{\"kind\":\"five_hour\",\"percentUsed\":50}]}")
          val accepted = request.send(backend)
          assertEquals(accepted.code.code, 200, accepted.body.toString)
          val before = value(pools.readings(PlanPool.ClaudePlan))
          assertEquals(before.size, 1)
          val _ = value(storage.leases.takeOver(Lease.Name.agents, Lease.Owner("quota:2"), Lease.Ttl(300L)))
          assert(request.send(backend).code.code >= 400)
          assertEquals(pools.readings(PlanPool.ClaudePlan), Right(before))
          val unknown = basicRequest
            .post(uri"http://127.0.0.1:${binding.port}/api/agents/quota/claude")
            .header("Authorization", Text.written)
            .contentType("application/json")
            .body("{\"source\":\"mod\",\"rateLimits\":[],\"unknown\":1}")
            .send(backend)
          assertEquals(unknown.code.code, 400)
        finally backend.close()
      }
    }

  test("expiry during a multi-window quota publication rolls every window back"):
    expiredDuringPublication(Lease.Ttl(300L), 61L)

  test("lease expiry during quota publication rolls every window back"):
    expiredDuringPublication(Lease.Ttl(1L), 2L)

  private def expiredDuringPublication(ttl: Lease.Ttl, seconds: Long): Unit =
    withStorage { (storage, pools, shared, clock) =>
      val tokens = issued(storage, clock, ttl)
      val authorizer = Authorizer(new Authorizer.Policy:
        def permits(principal: Principal): Set[operations.grant.Grant.Name] = Set.empty)
      val configured = settings
      val advancing = new Live[PlanRefresh.Settings]:
        def current: PlanRefresh.Settings =
          clock.advance(seconds)
          configured
      val controller = QuotaGuardControllers(tokens, pools, advancing, shared, authorizer, clock)
      val document =
        "{\"source\":\"mod\",\"rateLimits\":[{\"kind\":\"five_hour\",\"percentUsed\":50},{\"kind\":\"seven_day\",\"percentUsed\":10}]}"
      val input = readFromString[QuotaGuardInfo](document)
      assert(controller.answer(input, Some(Text.authorization), fail("human fallback")).isLeft)
      assertEquals(pools.readings(PlanPool.ClaudePlan), Right(Vector.empty))
    }

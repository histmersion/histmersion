package com.histmersion
package server

import config.automation.GenerationConfig
import config.settings.Layers
import domain.automation.agents.{Engine, Lease, RunService, RunSteps}
import domain.automation.agents.generation.AgentGeneration
import domain.kernel.creator.Creator
import domain.kernel.problem.Problems
import util.database.SharedMemory
import util.http.Http
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector
import util.runtime.{Graph, Hot, Live, Plan, Scope, Signal}
import util.settings.Setting

import java.time.Duration

abstract class RunGenerationContract extends RunSupervisorContract:
  private given Creator = Creator.unrecorded
  private def value[A](result: Either[Problems, A]): A = result.fold(problems => fail(problems.toString), identity)

  test("an executing run retains its generation until exit while later runs read the reloaded generation"):
    withJournal { (runs, leases, journal, clock) =>
      given Http = TestComposition.offline
      val layers = Layers
        .of(LibraryOracleServer.bundled, Layers.UserFile.none, Map.empty)
        .fold(problem => fail(problem.toString), identity)
      val graph = Graph[Layers, Http^{}](layers, clock)
      val memory = SharedMemory()
      val released = memory.cell(Vector.empty[AgentGeneration.Url])
      val seen = memory.cell(Vector.empty[AgentGeneration.Url])
      val hot = value(
        graph.node[AgentGeneration](
          Plan.Name("run.generation"),
          Vector.empty,
          Vector(Plan.Key("histmersion.server.public-url"))
        )(building =>
          GenerationConfig
            .settings(building.config.resolved)
            .left
            .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.server.public-url"))))
        )(using
          Hot.Release.idle { generation =>
            val _ = released.updateAndGet(_ :+ generation.agentMcp)
          },
          summon[Http]
        )
      )
      val generation = Live.of(graph, hot)
      val before = generation.current.agentMcp
      val began = Signal[Unit]()
      val continue = Signal[Unit]()
      val programs = new RunGenerations.Programs:
        def pipelines: Set[RunJobs.Pipeline] = Set(RunJobs.Pipeline("scripted"))
        def run(record: RunService.Record, steps: RunSteps)(using Hot.Pinned): Either[RunSteps.Halt, Unit] =
          val _ = (record, steps)
          val _ = seen.updateAndGet(_ :+ generation.retained.agentMcp)
          began.complete(())
          if continue.await(Duration.ofSeconds(15)).isEmpty then fail("the generation test did not release its run")
          val _ = seen.updateAndGet(_ :+ generation.retained.agentMcp)
          Right(())
      val workflows: Engine.Workflows = RunGenerations(graph, programs)
      val engine: Engine = Engine(
        runs,
        journal,
        leases,
        workflows,
        clock,
        memory,
        RunErrors(ServerAnswers()),
        RunSupervisorFixture.watchdog
      )
      val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("generation:1"), Lease.Ttl(30L)))
      val first = value(engine.start(lease, RunSupervisorFixture.request(RunJobs.Target("first"))))
      val queued = value(engine.start(lease, RunSupervisorFixture.request(RunJobs.Target("queued"))))
      Scope.supervised {
        val running = Scope.fork(engine.execute(lease, first.row.id))
        assert(began.await(Duration.ofSeconds(15)).isDefined)
        val after = layers
          .withUserText("histmersion.server.public-url = \"https://new.invalid\"")
          .fold(problem => fail(problem.toString), identity)
        val _ = value(graph.reload(after, Set(Plan.Key("histmersion.server.public-url")), Duration.ZERO))
        assertEquals(released.get(), Vector.empty)
        val next = generation.current.agentMcp
        assert(next != before)
        continue.complete(())
        val _ = value(running.join())
        assertEquals(seen.get(), Vector(before, before))
        assertEquals(released.get(), Vector.empty)
        val _ = value(engine.execute(lease, queued.row.id))
        assertEquals(seen.get(), Vector(before, before, before, before))
        assertEquals(released.get(), Vector(before))
        val second = value(engine.start(lease, RunSupervisorFixture.request(RunJobs.Target("second"))))
        val _ = value(engine.execute(lease, second.row.id))
        assertEquals(seen.get(), Vector(before, before, before, before, next, next))
        val restored = value(engine.start(lease, RunSupervisorFixture.request(RunJobs.Target("restored"))))
        val latest = after
          .withUserText("histmersion.server.public-url = \"https://restored.invalid\"")
          .fold(problem => fail(problem.toString), identity)
        val _ = value(graph.reload(latest, Set(Plan.Key("histmersion.server.public-url")), Duration.ZERO))
        assertEquals(released.get(), Vector(before))
        value(engine.reconcile(lease))
        assertEquals(released.get(), Vector(before, next))
        val current = generation.current.agentMcp
        val _ = value(engine.execute(lease, restored.row.id))
        assertEquals(seen.get().takeRight(2), Vector(current, current))
      }
      graph.close()
    }

  test("a refused queued-generation admission rolls back the run and releases its retention"):
    withJournal { (runs, leases, journal, clock) =>
      val memory = SharedMemory()
      val dropped = memory.cell(Vector.empty[RunJobs.Target])
      val programs = new Engine.Workflows:
        def pipelines: Set[RunJobs.Pipeline] = Set(RunJobs.Pipeline("scripted"))
        override def queued(record: RunService.Record): Either[Problems, Unit] =
          val _ = record
          Left(NonEmptyVector.one(Engine.Refused.Interrupted))
        override def released(record: RunService.Record): Unit =
          val _ = dropped.updateAndGet(_ :+ record.row.target)
        def run(record: RunService.Record, steps: RunSteps): Either[RunSteps.Halt, Unit] =
          val _ = (record, steps)
          fail("a refused admission reached the workflow")
      val engine = Engine(
        runs,
        journal,
        leases,
        programs,
        clock,
        memory,
        RunErrors(ServerAnswers()),
        RunSupervisorFixture.watchdog
      )
      val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("generation:1"), Lease.Ttl(30L)))
      assert(engine.start(lease, RunSupervisorFixture.request(RunJobs.Target("refused"))).isLeft)
      assertEquals(runs.listed, Right(Vector.empty))
      assertEquals(dropped.get(), Vector(RunJobs.Target("refused")))
    }

package com.histmersion
package server

import domain.automation.agents.{RunService, RunState}
import domain.automation.managers.{Cron, Manager, ManagerService}
import domain.automation.scheduler.{Pass, Ranking, Schedule, SchedulerService}
import domain.automation.subjects.Goal
import domain.automation.workflows.ManagerKindDefinition
import domain.kernel.creator.Creator
import domain.kernel.principal.Principal
import domain.kernel.problem.{Outcome, Problems}
import util.jobs.RunJobs

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

trait SchedulerServiceContract extends FunSuite:
  protected def withEngine[A](use: SupervisorContract.Engine => A): A

  private given Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Cli))

  private def done[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  private def passes(
      engine: SupervisorContract.Engine,
      settings: SchedulerService.Settings,
      drain: Pass.Drain
  ): SchedulerService =
    engine.strategies.service(
      SchedulerFixture
        .Snapshots(engine.managers, engine.runs, Vector(SupervisorContract.Scripted()), Vector.empty, drain),
      settings
    )

  private def one: SchedulerService.Settings =
    SchedulerFixture.settings(maxRuns = Pass.Places(1), managerRuns = Pass.Places(5))

  private def manager(engine: SupervisorContract.Engine, id: Manager.Id): Manager =
    done(
      engine.managers.create(
        ManagerService.Created(
          id,
          ManagerKindDefinition.Kind("scripted"),
          Option.empty[Goal.Slug],
          Manager.State.Active,
          Manager.PauseRuns(literal = false),
          Manager.Config.empty,
          None,
          None
        )
      )
    )

  private def item(engine: SupervisorContract.Engine, into: Manager.Id, target: String): Manager.Item =
    done(
      engine.managers.add(
        SupervisorContract.Scripted.added(SupervisorContract.Named.target(target)).modify(_.key.manager).setTo(into)
      )
    )

  private def activated(engine: SupervisorContract.Engine, found: Manager.Item): Manager.Item =
    done(
      engine.managers.transition(
        found.id,
        Manager.Item.Status.Pending,
        Manager.Item.Change.of(found).modify(_.status).setTo(Manager.Item.Status.Active),
        Manager.Item.Status.Move.Proceed
      )
    )

  private def personRun(engine: SupervisorContract.Engine): RunService.Record =
    done(
      engine.runs.start(
        engine.lease,
        RunService.Request(
          pipeline = RunJobs.Pipeline("review-article"),
          target = RunJobs.Target("walls"),
          params = RunJobs.Document("{}"),
          dry = RunJobs.Dry.No,
          starter = Some(Principal.Local)
        )
      )
    )

  private def started(decision: SchedulerService.Decision): Vector[Manager.Item.Id] =
    decision.started.map(_.candidate.item.id)

  private def waits(decision: SchedulerService.Decision): Vector[(Manager.Item.Id, Pass.Why)] =
    decision.waiting.map(waiting => waiting.candidate.item.id -> waiting.why)

  test("a person's run takes a place; a run that waits for a person frees it"):
    withEngine { engine =>
      val _ = manager(engine, Manager.Id("review"))
      val walls = item(engine, Manager.Id("review"), "walls")
      val run = personRun(engine)
      val full = done(passes(engine, one, Pass.Drain.Working).dry)
      assertEquals((started(full), waits(full)), (Vector.empty, Vector(walls.id -> Pass.Why.NoPlaceFree)))
      val _ = done(engine.runs.transition(engine.lease, run.row.id, expected = RunState.Queued, to = RunState.Running))
      val _ = done(engine.runs.transition(engine.lease, run.row.id, expected = RunState.Running, to = RunState.Waiting))
      assertEquals(started(done(passes(engine, one, Pass.Drain.Working).dry)), Vector(walls.id))
    }

  test("a manager's most runs and another writer on the same target keep items waiting"):
    withEngine { engine =>
      val _ = manager(engine, Manager.Id("review"))
      val _ = manager(engine, Manager.Id("enrich"))
      val _ = activated(engine, item(engine, Manager.Id("review"), "walls"))
      val gates = item(engine, Manager.Id("review"), "gates")
      val walls = item(engine, Manager.Id("enrich"), "walls")
      val decision = done(
        passes(
          engine,
          SchedulerFixture.settings(maxRuns = Pass.Places(4), managerRuns = Pass.Places(1)),
          Pass.Drain.Working
        ).dry
      )
      assertEquals(started(decision), Vector.empty)
      assertEquals(
        waits(decision).toSet,
        Set(gates.id -> Pass.Why.ManagerFull(Manager.Id("review")), walls.id -> Pass.Why.Busy)
      )
    }

  test("#130: a dry pass starts, writes and spends nothing and reports the free places; a live pass is the status"):
    withEngine { engine =>
      val _ = manager(engine, Manager.Id("review"))
      val walls = item(engine, Manager.Id("review"), "walls")
      val scheduler = passes(engine, one, Pass.Drain.Working)
      val dry = done(scheduler.dry)
      assertEquals(
        (dry.mode, started(dry), dry.snapshot.occupied),
        (SchedulerService.Mode.Dry, Vector(walls.id), Pass.Places(0))
      )
      assertEquals(done(engine.managers.item(walls.id)).status, Manager.Item.Status.Pending)
      assertEquals(done(engine.runs.listed), Vector.empty)
      assertEquals(done(scheduler.status).decision.mode, SchedulerService.Mode.Dry)
      val _ = done(scheduler.pass(Set.empty))
      assertEquals(done(scheduler.status).decision.mode, SchedulerService.Mode.Live)
    }

  test("#129: the schedule lists the pass's own waits and reasons, the crons' next firings and the last pass's time"):
    withEngine { engine =>
      val _ = manager(engine, Manager.Id("review"))
      val _ = done(
        engine.managers.configured(Manager.Id("review"), Manager.Config.empty, Some(Cron.Text("0 6 * * *")), None)
      )
      val walls = item(engine, Manager.Id("review"), "walls")
      val gates = item(engine, Manager.Id("review"), "gates")
      val scheduler = passes(engine, one, Pass.Drain.Working)
      val before = done(scheduler.schedule)
      assertEquals((before.mode, before.lastPass), (SchedulerService.Mode.Dry, None))
      val fresh = done(scheduler.status)
      assertEquals((fresh.lastPass, fresh.decision.snapshot.occupied), (None, Pass.Places(0)))
      val decision = done(scheduler.pass(Set.empty))
      val schedule = done(scheduler.schedule)
      assertEquals((schedule.mode, schedule.lastPass), (SchedulerService.Mode.Live, Some(decision.snapshot.at)))
      assertEquals(schedule.goals.map(_.goal), Vector(None))
      val row = schedule.goals.head
      assertEquals(row.started, Vector(walls.id))
      assertEquals(
        row.waiting.map(found => (found.item, found.why, found.position)),
        decision.waiting.map(found => (found.candidate.item.id, found.why, found.position))
      )
      assertEquals(row.waiting.map(_.item), Vector(gates.id))
      val expected = Cron
        .parse(Cron.Text("0 6 * * *"))
        .toOption
        .flatMap(_.next(Manager.Time.firing(schedule.at)))
        .map(Manager.Time.of)
      assertEquals(row.firings.map(_.next), expected.map(Schedule.Next.At(_)).toVector)
      assertEquals(done(scheduler.status).lastPass, Some(decision.snapshot.at))
    }

  test("the drain admits nothing; every candidate waits for it"):
    withEngine { engine =>
      val _ = manager(engine, Manager.Id("review"))
      val walls = item(engine, Manager.Id("review"), "walls")
      val drained = done(passes(engine, one, Pass.Drain.Draining).pass(Set.empty))
      assertEquals((started(drained), waits(drained)), (Vector.empty, Vector(walls.id -> Pass.Why.Draining)))
    }

  test("a strategy is kept with who chose it, a fresh service reads it, and default goes back to config"):
    withEngine { engine =>
      val first = passes(engine, one, Pass.Drain.Working)
      val chosen =
        done(first.choose(SchedulerService.Choice.Use(Ranking.Strategy.GoalFirst), SchedulerService.By("owner")))
      assertEquals(
        (chosen.decision.strategy, chosen.decision.from, chosen.chosen.flatMap(_.by)),
        (Ranking.Strategy.GoalFirst, SchedulerService.From.Person, Some(SchedulerService.By("owner")))
      )
      val fresh = done(passes(engine, one, Pass.Drain.Working).status)
      assertEquals(fresh.chosen.map(_.strategy), Some(Ranking.Strategy.GoalFirst))
      assert(fresh.chosen.exists(_.at.isDefined), fresh.toString)
      val back = done(first.choose(SchedulerService.Choice.Default, SchedulerService.By("owner")))
      assertEquals((back.decision.strategy, back.chosen), (Ranking.Strategy.TypeBalanced, None))
    }

  test("why answers by id and by an open item's target; an unknown target is not found"):
    withEngine { engine =>
      val _ = manager(engine, Manager.Id("review"))
      val walls = item(engine, Manager.Id("review"), "walls")
      val gates = item(engine, Manager.Id("review"), "gates")
      val scheduler = passes(engine, one, Pass.Drain.Working)
      val _ = done(scheduler.pass(Set.empty))
      assertEquals(
        done(scheduler.why(SchedulerService.Asked.Item(gates.id))).code,
        SchedulerService.Explanation.Code.Waiting(Pass.Why.NoPlaceFree, SchedulerService.Position(1))
      )
      val byTarget = done(scheduler.why(SchedulerService.Asked.Target(SupervisorContract.Named.target("walls"))))
      assertEquals(byTarget.item.id, walls.id)
      assertEquals(
        byTarget.code,
        SchedulerService.Explanation.Code.Started(Ranking.Reason.Chosen(Ranking.Strategy.TypeBalanced))
      )
      assertEquals(
        scheduler
          .why(SchedulerService.Asked.Target(SupervisorContract.Named.target("towers")))
          .left
          .map(_.toVector.map(_.outcome)),
        Left(Vector(Outcome.NotFound))
      )
    }

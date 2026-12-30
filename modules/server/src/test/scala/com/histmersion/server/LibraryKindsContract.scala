package com.histmersion
package server

import domain.automation.agents.{RunOptions, RunOptionsParser, RunState}
import domain.automation.managers.{Cron, Manager, ManagerService}
import domain.automation.subjects.{Approval, Goal}
import domain.automation.workflows.ManagerKindDefinition
import domain.kernel.creator.Creator
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.managers.{EnrichKind, IngestBacklog, WatchKind}
import util.jobs.RunJobs
import util.runtime.Live

import hearth.kindlings.optics.syntax.*

import java.time.Instant

abstract class LibraryKindsContract extends SupervisorContract:
  import SupervisorContract.{Named, Timed}

  private given Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Cli))

  private def found[A](answer: Either[Problems, A]): A = answer.fold(problems => fail(problems.toString), identity)

  private def tin: Citekey = Citekey("zq2001_tin")
  private def lead: Citekey = Citekey("zq2002_lead")
  private def goal: Goal.Slug = Goal.Slug("zq-goal")

  import LibraryKindsContract.Ports

  private def created(
      engine: SupervisorContract.Engine,
      id: Manager.Id,
      kind: ManagerKindDefinition,
      goal: Option[Goal.Slug],
      config: Manager.Config,
      cron: Option[Cron.Text]
  ): Manager =
    found(
      engine.managers.create(
        ManagerService.Created(
          id,
          kind.kind,
          goal,
          Manager.State.Active,
          Manager.PauseRuns(literal = false),
          config,
          cron,
          cron.map(_ => Timed.firing(Instant.parse("2026-11-01T00:00:00Z")))
        )
      )
    )

  private def status(engine: SupervisorContract.Engine, item: Manager.Item): Manager.Item = found(
    engine.managers.item(item.id)
  )

  private def watching: WatchKind = WatchKind(
    Ports,
    Ports,
    Live.fixed(WatchKind.Settings(Cron.Text("@weekly"), Manager.Config.Count(1), Manager.Config.Count(5))),
    RunOptionsParser
  )

  private def site(engine: SupervisorContract.Engine): ManagerKindDefinition.Site = new ManagerKindDefinition.Site:
    def add(added: Manager.Item.Added): Either[Problems, Manager.Item] = engine.managers.add(added)
    def chain(into: Manager.Id, added: Manager.Item.Added): Either[Problems, Manager.Item] = engine.managers.add(added)
    def event(written: Manager.Event.Written): Either[Problems, Manager.Event] = engine.managers.appended(written)
    def approval(id: Approval.Id): Either[Problems, ManagerKindDefinition.Decided] =
      Right(ManagerKindDefinition.Decided.Open)
    def items(id: Manager.Id, statuses: Set[Manager.Item.Status]): Either[Problems, Vector[Manager.Item]] =
      engine.managers.items(id, statuses)
    def standing(id: Manager.Id): Either[Problems, Vector[Manager.Hint]] =
      engine.managers.hints(id, Manager.Hint.Listed.Live)
    def now: Manager.Time = Timed.at(Instant.parse("2026-12-01T00:00:00Z"))

  test("enrich: an ingested source already enriched settles without a run; a person's asks again; a gone one cancels"):
    withEngine { engine =>
      val kind = EnrichKind(Ports, RunOptionsParser)
      val manager = created(engine, EnrichKind.manager, kind, None, Manager.Config.empty, None)
      val ingested = found(engine.managers.add(EnrichKind.ingested(tin)))
      val gone = found(engine.managers.add(EnrichKind.ingested(Citekey("zq2003_gone"))))
      val supervising = supervisor(engine, kind, Map.empty)
      assertEquals(found(supervising.tick(engine.lease)).started, Vector.empty)
      val asked = found(engine.managers.add(EnrichKind.added(manager, lead)))
      assertEquals(found(supervising.tick(engine.lease)).started, Vector(asked.id))
      assertEquals(status(engine, ingested).status, Manager.Item.Status.Done)
      assertEquals(status(engine, ingested).run, None)
      assertEquals(status(engine, ingested).outcome, Some(Manager.Item.Outcome("already enriched: it has notes")))
      assertEquals(status(engine, gone).status, Manager.Item.Status.Cancelled)
      val run = found(engine.runs.found(status(engine, asked).run.getOrElse(fail("no run"))))
      assertEquals(run.row.pipeline, RunJobs.Pipeline("enrich-source"))
      assertEquals(run.row.target, RunJobs.Target("zq2002_lead"))
    }

  test("enrich: the kind expands an asked source to itself and refuses a target that names nothing"):
    withEngine { engine =>
      val kind = EnrichKind(Ports, RunOptionsParser)
      val manager = created(engine, EnrichKind.manager, kind, None, Manager.Config.empty, None)
      val expansion = found(kind.expand(manager, EnrichKind.item, Vector(Named.target("zq2001_tin")), site(engine)))
      assertEquals(expansion.added.map(_.key.target), Vector(Named.target("zq2001_tin")))
      assert(kind.target(EnrichKind.item, Named.target("zq2003_gone")).isLeft)
      assert(kind.expand(manager, EnrichKind.item, Vector(Named.target("nothing here")), site(engine)).isLeft)
    }

  test("watch: a firing adds the goal's sweep, it starts with the legal auto-ingest allowance and settles swept"):
    withEngine { engine =>
      val kind = watching
      val config = Manager.Config.empty
        .modify(_.sweeps)
        .setTo(Some(Vector(Manager.Config.Sweep("acquisition"))))
        .modify(_.autoIngest)
        .setTo(Some(Manager.Config.Flag(literal = true)))
        .modify(_.autoIngestPerDay)
        .setTo(Some(Manager.Config.Count(2)))
      val manager = created(engine, Manager.Id("watch:zq-goal"), kind, Some(goal), config, Some(Cron.Text("@daily")))
      val backlog = found(
        engine.managers.add(
          Manager.Item.Added(
            Manager.Item.Key(manager.id, WatchKind.ingest, Named.target("10.5555/zq.backlog")),
            Manager.Item.Priority.person,
            None,
            Manager.Item.State.empty,
            Manager.Item.Origin.Selection
          )
        )
      )
      val supervising = supervisor(engine, kind, Map.empty)
      val first = found(supervising.tick(engine.lease))
      assertEquals(first.fired, Vector(manager.id))
      val items = found(engine.managers.items(manager.id, Set.empty))
      val sweep = items.find(_.kind == WatchKind.sweep).getOrElse(fail("no sweep"))
      assertEquals(sweep.origin, Manager.Item.Origin.Cron)
      assertEquals(items.exists(_.kind == WatchKind.currency), false)
      assertEquals(first.started, Vector(sweep.id))
      assertEquals(status(engine, backlog).status, Manager.Item.Status.Pending)
      val run = status(engine, sweep).run.getOrElse(fail("no run"))
      val options = found(RunOptionsParser.read(found(engine.runs.found(run)).row.params))
      assertEquals(options.autoIngest, Some(RunOptions.Count(1)))
      assertEquals(options.oaBacklog, None)
      val _ = found(engine.runs.transition(engine.lease, run, expected = RunState.Queued, to = RunState.Running))
      val _ = found(engine.runs.transition(engine.lease, run, expected = RunState.Running, to = RunState.Done))
      val settled = found(supervising.tick(engine.lease))
      assertEquals(settled.evaluated, Vector(sweep.id))
      assertEquals(status(engine, sweep).status, Manager.Item.Status.Done)
      assert(
        found(engine.managers.events(manager.id, None, Manager.Event.Limit(20)))
          .exists(_.kind == Manager.Event.Kind.Swept),
        "the swept event"
      )
      assertEquals(kind.marks(status(engine, sweep)).map(_.label), Vector(ManagerKindDefinition.Note("last sweep")))
      assertEquals(status(engine, backlog).status, Manager.Item.Status.Pending)
    }

  test("watch: a sweep of a goal that no longer exists is cancelled, and a firing leaves an open sweep to finish"):
    withEngine { engine =>
      val kind = watching
      val manager =
        created(engine, Manager.Id("watch:zq-gone"), kind, Some(Goal.Slug("zq-gone")), Manager.Config.empty, None)
      val swept = found(
        engine.managers.add(
          Manager.Item.Added(
            Manager.Item.Key(manager.id, WatchKind.currency, Named.target("zq-gone")),
            Manager.Item.Priority.none,
            None,
            Manager.Item.State.empty,
            Manager.Item.Origin.Cron
          )
        )
      )
      val _ = found(supervisor(engine, kind, Map.empty).tick(engine.lease))
      assertEquals(status(engine, swept).status, Manager.Item.Status.Cancelled)
      val open = found(
        engine.managers.add(
          Manager.Item.Added(
            Manager.Item.Key(manager.id, WatchKind.sweep, Named.target("zq-gone")),
            Manager.Item.Priority.none,
            None,
            Manager.Item.State.empty,
            Manager.Item.Origin.Person
          )
        )
      )
      val fired = found(kind.fire(found(engine.managers.found(manager.id)), site(engine))).map(_.key.kind)
      assertEquals(fired, Vector(WatchKind.currency))
      assertEquals(status(engine, open).status, Manager.Item.Status.Pending)
    }

object LibraryKindsContract:
  object Ports extends EnrichKind.Sources, WatchKind.Goals, WatchKind.Ingests:
    def today(manager: Manager.Id, now: Manager.Time): Either[Problems, IngestBacklog.Count] =
      Right(IngestBacklog.Count(1))
    def sharedLeft(now: Manager.Time): Either[Problems, Option[IngestBacklog.Count]] = Right(None)
    def sharedCap(now: Manager.Time): Either[Problems, Option[IngestBacklog.Count]] = Right(None)
    def backlog(manager: Manager.Id): Either[Problems, Option[WatchKind.Waiting]] = Right(None)
    def current(citekey: Citekey): Either[Problems, Option[Citekey]] = Right(
      Option.when(citekey != Citekey("zq2003_gone"))(citekey)
    )
    def enriched(citekey: Citekey): Either[Problems, Option[EnrichKind.Enriched]] = Right(
      Option.when(citekey == Citekey("zq2001_tin") || citekey == Citekey("zq2002_lead"))(
        EnrichKind.Enriched("it has notes")
      )
    )
    def cited(target: Manager.Item.Target): Either[Problems, Option[Vector[Citekey]]] = Right(None)
    def goal(slug: Goal.Slug): Either[Problems, Option[Goal.Slug]] = Right(
      Option.when(slug == Goal.Slug("zq-goal"))(slug)
    )

package com.histmersion
package server

import domain.automation.autopilot.AutopilotPolicy
import domain.automation.focus.{FocusService, GoalFocus}
import domain.automation.goals.{GoalRecordService, GoalService}
import domain.automation.managers.{Cron, Manager, ManagerService}
import domain.automation.subjects.{Goal, Subject, SubjectService}
import domain.automation.worklists.{QueueItem, QueueService}
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.paging.Paging
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.acquisition.{
  Attempt,
  AttemptService,
  Candidate,
  CandidateService,
  Recheck,
  Searching,
  Sweeping,
  Work,
  Worklist,
  WorklistService
}
import domain.library.managers.{GoalSeeding, IngestBacklog, Seeding, WatchBacklog, WatchKind}
import domain.library.sources.SourceService
import domain.library.stored.OaWorkDocument
import kernel.Newtype
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

abstract class GoalSeedingContract extends FunSuite:
  import GoalSeedingContract.*

  protected def withWorld[A](use: World => A): A

  private given Creator = GoalSeeding.creator
  private inline given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)

  private def ok[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  private def goal(
      world: World,
      slug: Goal.Slug,
      links: Vector[(Goal.Link.Kind, Subject)] = Vector.empty,
      status: Goal.Status = Goal.Status.Planned
  ): Unit =
    val _ = ok(
      world.records.put(
        slug,
        GoalRecordService.Put(
          Goal.Title("Bronze Age walls"),
          status,
          None,
          Vector.empty,
          Vector.empty,
          start = None,
          end = None,
          None
        )
      )
    )
    links.foreach((kind, ref) => ok(world.records.link(slug, kind, ref, None)))
    world.known.goal(
      Goal(slug, Goal.Title("Bronze Age walls"), status),
      links.map((kind, ref) => Goal.Link(slug, kind, ref))
    )

  private def watcher(world: World, slug: Goal.Slug, state: Manager.State = Manager.State.Active): Manager.Id =
    ok(
      world.managers.create(
        ManagerService.Created(
          Texts.watcher(slug),
          WatchKind.kind,
          Some(slug),
          state,
          Manager.PauseRuns(literal = false),
          Manager.Config.empty,
          Option.empty[Cron.Text],
          Option.empty[Cron.Time]
        )
      )
    ).id

  private def seeding(world: World, settings: Seeding.Settings, works: Map[Goal.Slug, Vector[Work]]): GoalSeeding =
    val searching = Searching.Known(
      works.map((slug, found) =>
        Candidate.WatchKey(
          Worklist.Goal.lift.carried(slug),
          Candidate.WatchKind.Query,
          Candidate.Subject("Bronze Age walls"),
          Candidate.Index("openalex")
        ) -> found
      ),
      Map.empty
    )
    val sweeping = Sweeping(
      world.candidates,
      world.sources,
      world.subjects,
      Sweeping.Known(Map.empty),
      world.worklist,
      searching,
      Live.fixed(sweepSettings),
      world.clock
    )
    GoalSeeding(
      world.goals,
      world.focus,
      world.managers,
      world.candidates,
      sweeping,
      backlog(world),
      world.queues,
      Live.fixed(settings),
      world.clock
    )

  private def backlog(world: World): WatchBacklog =
    WatchBacklog(
      world.managers,
      world.sources,
      world.worklist,
      world.attempts,
      world.records,
      world.queues,
      OaWorkDocument,
      noIngests,
      Live.fixed(
        IngestBacklog.Settings(
          drainPerTick = IngestBacklog.Count(3),
          autoIngestPerDay = Manager.Config.Count(5),
          retries = Manager.Retries(Manager.Config.Minutes(5), Manager.Config.Minutes(60), Manager.Config.Count(3))
        )
      ),
      Live.fixed(Recheck.Settings(Recheck.Count(5), Recheck.Count(20), Attempt.Kept(5))),
      world.clock
    )

  private def now(world: World): AutopilotPolicy.At = AutopilotPolicy.At.lift.rewrapped(Manager.Time.at(world.clock))

  private def candidates(world: World, slug: Goal.Slug, state: Candidate.State): Vector[Candidate.Doi] =
    ok(
      world.candidates.list(
        CandidateService.Asked(Some(Worklist.Goal.lift.carried(slug)), state, Paging.Size(100), Candidate.Offset.start)
      )
    ).candidates.map(_.doi)

  private def parked(world: World, watcher: Manager.Id): Vector[Manager.Item.Target] =
    ok(world.managers.items(watcher, Set(Manager.Item.Status.Pending))).filter(_.kind == WatchKind.ingest).map(_.target)

  test("a sourceless goal is swept with no model; its legal open-access finds wait in its watcher's backlog"):
    withWorld { world =>
      goal(world, walls)
      val watching = watcher(world, walls)
      val works = Vector(open("10.5555/zq.o1"), closed("10.5555/zq.c1"), open("10.5555/zq.o2"), open("10.5555/zq.o3"))
      val seeded = ok(seeding(world, settings(goals = 2, perGoal = 2), Map(walls -> works)).seeded(now(world)))
      assertEquals(
        seeded,
        Vector(
          GoalSeeding.Seeded.Swept(
            GoalSeeding.Sweep(walls, Candidate.Count(4), Candidate.Count(4), GoalSeeding.Queued(2))
          )
        )
      )
      assertEquals(
        parked(world, watching),
        Vector(Manager.Item.Target("10.5555/zq.o1"), Manager.Item.Target("10.5555/zq.o2"))
      )
      assertEquals(
        candidates(world, walls, Candidate.State.Queued).toSet,
        Set(Candidate.Doi("10.5555/zq.o1"), Candidate.Doi("10.5555/zq.o2"))
      )
      assertEquals(
        candidates(world, walls, Candidate.State.New).toSet,
        Set(Candidate.Doi("10.5555/zq.c1"), Candidate.Doi("10.5555/zq.o3"))
      )
      val events = ok(world.managers.events(watching, None, Manager.Event.Limit(20)))
      assertEquals(events.count(_.kind == Manager.Event.Kind.Swept), 1)
      val logged = ok(world.queues.listed(QueueItem.List.Log)).map(item => Texts.of(item.text))
      assertEquals(logged.count(_.startsWith("seed before the plan: zq-walls: 4 found")), 1, logged.toString)
    }

  test("a goal swept within every-hours waits; past them it is swept again and offers the rest"):
    withWorld { world =>
      goal(world, walls)
      val watching = watcher(world, walls)
      val works = Vector(open("10.5555/zq.o1"), open("10.5555/zq.o2"))
      val pass = seeding(world, settings(goals = 2, perGoal = 1), Map(walls -> works))
      val _ = ok(pass.seeded(now(world)))
      world.clock.advance(23L * 3600L)
      assertEquals(ok(pass.seeded(now(world))), Vector.empty)
      world.clock.advance(3600L)
      val again = ok(pass.seeded(now(world)))
      assertEquals(
        again,
        Vector(
          GoalSeeding.Seeded.Swept(
            GoalSeeding.Sweep(walls, Candidate.Count(2), Candidate.Count(0), GoalSeeding.Queued(1))
          )
        )
      )
      assertEquals(
        parked(world, watching),
        Vector(Manager.Item.Target("10.5555/zq.o1"), Manager.Item.Target("10.5555/zq.o2"))
      )
    }

  test("goals with a source, finished, unwatched or with a paused watcher are never seeded"):
    withWorld { world =>
      goal(world, Goal.Slug("zq-sourced"), Vector(Goal.Link.Kind.Source -> Subject("zq_source")))
      val _ = watcher(world, Goal.Slug("zq-sourced"))
      goal(world, Goal.Slug("zq-unwatched"))
      goal(world, Goal.Slug("zq-paused"))
      val _ = watcher(world, Goal.Slug("zq-paused"), Manager.State.Paused)
      goal(world, Goal.Slug("zq-done"), status = Goal.Status.Done)
      goal(world, Goal.Slug("zq-reviewed"), status = Goal.Status.Reviewed)
      val _ = watcher(world, Goal.Slug("zq-reviewed"))
      val _ = watcher(world, Goal.Slug("zq-done"))
      val pass = seeding(world, settings(goals = 5, perGoal = 5), Map.empty)
      assertEquals(ok(pass.due(now(world))), Vector.empty)
      assertEquals(ok(pass.seeded(now(world))), Vector.empty)
      assertEquals(ok(world.queues.listed(QueueItem.List.Log)).map(item => Texts.of(item.text)), Vector.empty)
    }

  test("at most goals-per-tick goals a pass, the pinned first, then the oldest; zero turns seeding off"):
    withWorld { world =>
      Vector("zq-a", "zq-b", "zq-c").map(Texts.slug).foreach { slug =>
        goal(world, slug)
        val _ = watcher(world, slug)
      }
      val _ = ok(world.focus.pinned(Goal.Slug("zq-c"), GoalFocus.Pin.Pinned))
      assertEquals(ok(seeding(world, settings(goals = 0, perGoal = 5), Map.empty).seeded(now(world))), Vector.empty)
      val chosen = ok(seeding(world, settings(goals = 2, perGoal = 5), Map.empty).due(now(world)))
      assertEquals(chosen.map(_.goal), Vector(Goal.Slug("zq-c"), Goal.Slug("zq-a")))
      val seeded = ok(seeding(world, settings(goals = 2, perGoal = 5), Map.empty).seeded(now(world)))
      assertEquals(seeded.flatMap(_.goalSwept), Vector(Goal.Slug("zq-c"), Goal.Slug("zq-a")))
      assertEquals(
        ok(seeding(world, settings(goals = 2, perGoal = 5), Map.empty).due(now(world))).map(_.goal),
        Vector(Goal.Slug("zq-b"))
      )
    }

  test("a work its watcher already holds is not queued again, and its candidate is still marked queued"):
    withWorld { world =>
      goal(world, walls)
      val watching = watcher(world, walls)
      val pass = seeding(world, settings(goals = 1, perGoal = 5), Map(walls -> Vector(open("10.5555/zq.o1"))))
      val _ = ok(
        backlog(world).parked(
          watching,
          IngestBacklog.Parked(
            Work.Doi("10.5555/zq.o1"),
            Work.Title("Held already"),
            None,
            Vector.empty,
            None,
            Vector(walls),
            IngestBacklog.Why("found by a sweep"),
            None,
            None
          ),
          None
        )
      )
      assertEquals(
        ok(pass.seeded(now(world))),
        Vector(
          GoalSeeding.Seeded.Swept(
            GoalSeeding.Sweep(walls, Candidate.Count(1), Candidate.Count(1), GoalSeeding.Queued(0))
          )
        )
      )
      assertEquals(parked(world, watching), Vector(Manager.Item.Target("10.5555/zq.o1")))
      assertEquals(candidates(world, walls, Candidate.State.Queued), Vector(Candidate.Doi("10.5555/zq.o1")))
    }

object GoalSeedingContract:
  final case class World(
      goals: GoalService,
      records: GoalRecordService,
      focus: FocusService,
      managers: ManagerService,
      candidates: CandidateService,
      sources: SourceService,
      subjects: SubjectService,
      worklist: WorklistService,
      attempts: AttemptService,
      queues: QueueService,
      known: Known,
      clock: LeaseServiceContract.Moving
  )

  trait Known:
    def goal(goal: Goal, links: Vector[Goal.Link]): Unit

  object Known:
    def stored: Known = new Known:
      def goal(goal: Goal, links: Vector[Goal.Link]): Unit = ()

  private def walls: Goal.Slug = Goal.Slug("zq-walls")

  extension (seeded: GoalSeeding.Seeded)
    private def goalSwept: Option[Goal.Slug] = seeded match
      case GoalSeeding.Seeded.Swept(sweep)  => Some(sweep.goal)
      case GoalSeeding.Seeded.Unswept(_, _) => None

  private def settings(goals: Int, perGoal: Int): Seeding.Settings =
    Seeding.Settings(
      goalsPerTick = Numbers.count(goals),
      everyHours = Seeding.Hours(24),
      ingestPerGoal = Numbers.count(perGoal)
    )

  private def sweepSettings: Sweeping.Settings = Sweeping.Settings(
    Vector(Candidate.Index("openalex")),
    Sweeping.Lookback(30),
    Searching.Limit(25),
    Sweeping.Most(5),
    Sweeping.Most(2),
    Sweeping.Most(5),
    Candidate.Abstract.Chars(600)
  )

  private def noIngests: WatchKind.Ingests = new WatchKind.Ingests:
    def today(manager: Manager.Id, now: Manager.Time): Either[Problems, IngestBacklog.Count] =
      Right(IngestBacklog.Count.none)
    def sharedLeft(now: Manager.Time): Either[Problems, Option[IngestBacklog.Count]] = Right(None)
    def sharedCap(now: Manager.Time): Either[Problems, Option[IngestBacklog.Count]] = Right(None)
    def backlog(manager: Manager.Id): Either[Problems, Option[WatchKind.Waiting]] = Right(None)

  private def open(doi: String): Work =
    Work.empty(Texts.doi(doi)).modify(_.access).setTo(Work.Access.Open).modify(_.title).setTo(Some(Texts.title(doi)))

  private def closed(doi: String): Work = Work.empty(Texts.doi(doi)).modify(_.title).setTo(Some(Texts.title(doi)))

  object Texts extends Newtype[String, Pure]:
    def slug(raw: String): Goal.Slug = Goal.Slug.lift.carried(carry(raw))
    def doi(raw: String): Work.Doi = Work.Doi.lift.carried(carry(raw))
    def title(raw: String): Work.Title = Work.Title.lift.carried(carry(s"A work $raw"))
    def watcher(goal: Goal.Slug): Manager.Id = Manager.Id.lift.carried(carry(s"watch:${unwrap(lift.carried(goal))}"))
    def of(text: QueueItem.Text): String = unwrap(lift.carried(text))

  object Numbers extends Newtype[Int, Pure]:
    def count(raw: Int): Seeding.Count =
      Seeding.Count.lift.parsed(carry(raw)).fold(refusal => throw IllegalArgumentException(refusal.toString), identity)

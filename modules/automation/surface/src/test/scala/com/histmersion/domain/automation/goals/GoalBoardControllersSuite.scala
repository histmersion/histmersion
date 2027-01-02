package com.histmersion
package domain.automation.goals

import api.automation.goals.Goal as WireGoal
import domain.automation.agents.{RunService, RunState}
import domain.automation.focus.{FocusService, GoalFocus}
import domain.automation.subjects.{Goal, Subject}
import domain.automation.workflows.ObjectiveProgress
import domain.automation.worklists.QueueService
import domain.kernel.creator.Creator
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.problem.Problems
import util.data.exchange.Carried
import util.database.SharedMemory
import util.identity.{IdentityExchange, Ids, Origin}
import util.jobs.RunJobs

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.Random

final class GoalBoardControllersSuite extends FunSuite:
  private val clock = Clock.fixed(Instant.parse("2026-12-20T10:00:00Z"), ZoneOffset.UTC)
  private given Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Cli))

  private def ok[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  private val settings = GoalBoard.Settings(recentDays = GoalBoard.Days(7), depthShown = GoalBoard.Depth(3))

  private val reviewing: ObjectiveProgress = new ObjectiveProgress:
    def objective: ObjectiveProgress.Objective = ObjectiveProgress.Objective("articles")
    def linked: Either[Problems, Map[Goal.Slug, Vector[Subject]]] = Right(Map.empty)
    def finished(subjects: Set[Subject]): Either[Problems, Set[Subject]] = Right(Set.empty)
    def facts(goals: Set[Goal.Slug]): Either[Problems, Map[Goal.Slug, ObjectiveProgress.Facts]] =
      Right(
        goals
          .filter(_ == Goal.Slug("zq-gates"))
          .map(slug =>
            slug -> ObjectiveProgress.Facts(
              sources = ObjectiveProgress.Count(4),
              articles = ObjectiveProgress.Count(3),
              unreviewed = ObjectiveProgress.Count(1),
              compileOpen = ObjectiveProgress.Count(0)
            )
          )
          .toMap
      )

  private val titles: GoalsFile.Titles = new GoalsFile.Titles:
    def titles(kind: Goal.Link.Kind, refs: Set[Subject]): Either[Problems, Map[Subject, GoalsFile.Title]] =
      Right(refs.filter(_ == Subject("zq_gate_article")).map(_ -> GoalsFile.Title("The gates of the city")).toMap)

  final private class World:
    private val memory = SharedMemory()
    private val goalState = memory.cell(GoalService.State.empty)
    private val identity = IdentityExchange.InMemory(memory.cell(IdentityExchange.State.empty))
    private val site = Carried.Site(
      clock,
      Ids(clock, Random(41)),
      Id.v7[Origin](Instant.parse("2026-12-05T10:00:00Z"), Id.Random(high = 1L, low = 2L))
    )
    val goals: GoalService = GoalService.InMemory(goalState, identity, site)
    val records: GoalRecordService = GoalRecordService.InMemory(goalState, identity, site)
    private val queues = QueueService.InMemory(memory.cell(Vector.empty), site)
    val focus: FocusService = FocusService.InMemory(memory.cell(FocusService.State.empty), goals, queues, clock)

    def goal(slug: Goal.Slug, status: Goal.Status, parent: Option[Goal.Slug]): Unit =
      val _ = ok(
        records.put(
          slug,
          GoalRecordService.Put(
            Goal.Title("A goal"),
            status,
            None,
            Vector.empty,
            Vector.empty,
            start = None,
            end = None,
            parent = parent
          )
        )
      )

    def board: GoalBoardControllers =
      GoalBoardControllers(goals, Vector(reviewing), Some(focus), None, titles, settings, clock)

  private def running(goal: RunJobs.Goal, state: RunState): RunService.Record =
    RunService.Record(
      RunJobs
        .Row(
          IdSource.counting(clock.instant()).next[RunJobs.Row](),
          RunJobs.Status.lift.carried(state.wire),
          RunJobs.Pipeline("review-article"),
          RunJobs.Target("zq_gate_article"),
          RunJobs.Document("{}"),
          RunJobs.Dry.No,
          Creator.Unknown(None),
          created = RunJobs.Stamp.now(clock),
          updated = RunJobs.Stamp.now(clock)
        )
        .modify(_.specification.goal)
        .setTo(Some(goal)),
      state
    )

  test("the board puts a goal and its sub-goals in one lane, each in its status's column, with its facts"):
    val world = World()
    world.goal(Goal.Slug("zq-walls"), Goal.Status.Seeding, None)
    world.goal(Goal.Slug("zq-gates"), Goal.Status.Planned, Some(Goal.Slug("zq-walls")))
    world.goal(Goal.Slug("zq-amber"), Goal.Status.Done, None)
    val _ = ok(world.records.link(Goal.Slug("zq-gates"), Goal.Link.Kind.Article, Subject("zq_gate_article"), None))
    val _ = ok(world.focus.pinned(Goal.Slug("zq-amber"), GoalFocus.Pin.Pinned))
    val board = ok(world.board.board)
    assertEquals(
      board.columns,
      Vector(
        WireGoal.Status("planned"),
        WireGoal.Status("seeding"),
        WireGoal.Status("compiled"),
        WireGoal.Status("reviewed"),
        WireGoal.Status("done")
      )
    )
    assertEquals(board.depthShown, WireGoal.Board.Depth(3))
    assertEquals(board.since, WireGoal.At.lift.carried(GoalBoard.At.since(clock, GoalBoard.Days(7))))
    assertEquals(
      board.lanes.map(lane => (lane.root, lane.cards.map(card => (card.goal.slug, card.depth)))),
      Vector(
        Some(WireGoal.Slug("zq-walls")) -> Vector(
          WireGoal.Slug("zq-walls") -> WireGoal.Board.Depth(0),
          WireGoal.Slug("zq-gates") -> WireGoal.Board.Depth(1)
        ),
        None -> Vector(WireGoal.Slug("zq-amber") -> WireGoal.Board.Depth(0))
      )
    )
    val cards = board.lanes.flatMap(_.cards).map(card => card.goal.slug -> card).toMap
    val walls = cards(WireGoal.Slug("zq-walls"))
    val gates = cards(WireGoal.Slug("zq-gates"))
    assertEquals(gates.own, WireGoal.Board.Progress(done = WireGoal.Count(2), total = WireGoal.Count(3)))
    assertEquals(gates.sources, WireGoal.Count(4))
    assertEquals(walls.own, WireGoal.Board.Progress(done = WireGoal.Count(0), total = WireGoal.Count(0)))
    assertEquals(walls.rollup, WireGoal.Board.Progress(done = WireGoal.Count(2), total = WireGoal.Count(3)))
    assertEquals(
      walls.spread.filter(_.count != WireGoal.Count(0)),
      Vector(WireGoal.Board.Spread(WireGoal.Status("planned"), WireGoal.Count(1)))
    )
    assertEquals(
      gates.recent.own.map(article => (article.slug, article.title)),
      Vector(WireGoal.Link.Ref("zq_gate_article") -> Some(WireGoal.Link.Title("The gates of the city")))
    )
    assertEquals(walls.recent.within, WireGoal.Count(1))
    assertEquals(walls.recent.own, Vector.empty)
    assertEquals(cards(WireGoal.Slug("zq-amber")).focus.pinned, WireGoal.Board.Flag(literal = true))
    assertEquals(walls.focus.pinned, WireGoal.Board.Flag(literal = false))

  test("the board of no goals has no lanes"):
    assertEquals(ok(World().board.board).lanes, Vector.empty)

  test("only running runs count as work now, under the goal a renamed slug names"):
    val world = World()
    world.goal(Goal.Slug("zq-walls"), Goal.Status.Seeding, None)
    val _ = ok(world.records.rename(Goal.Slug("zq-walls"), Goal.Slug("zq-ramparts")))
    val state = ok(world.goals.snapshot)
    val facts = GoalBoardControllers.facts(
      state,
      Map.empty,
      Vector.empty,
      Vector(
        running(RunJobs.Goal("zq-walls"), RunState.Running),
        running(RunJobs.Goal("zq-ramparts"), RunState.Running),
        running(RunJobs.Goal("zq-ramparts"), RunState.Done)
      )
    )
    assertEquals(facts(Goal.Slug("zq-ramparts")).working, GoalBoard.Count(2))
    assertEquals(facts.keySet, Set(Goal.Slug("zq-ramparts")))

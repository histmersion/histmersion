package com.histmersion
package server

import domain.automation.agents.{ApprovalCheckpoint, RunOptions, RunOptionsParser}
import domain.automation.approvals.{ApprovalService, StoredProposals}
import domain.automation.autopilot.AutopilotPolicy
import domain.automation.goals.GoalRecordService
import domain.automation.managers.{Manager, ManagerService}
import domain.automation.subjects.{Approval, Goal}
import domain.automation.workflows.{ManagerKindDefinition, WorkflowDefinition}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.library.search.Search
import domain.research.articles.CoverageService
import domain.research.stored.{CompileSpecs, ReviewStates}
import domain.research.workflows.{
  CompileArticle,
  InferFilter,
  PlannedCompiles,
  ResearchStorage,
  ReviewArticle,
  ReviewManagerKind,
  ReviewManagerPolicy,
  SeedManagerKind
}
import domain.research.workflows.ReviewManagerPolicy.{Count, Switch}
import util.jobs.RunJobs

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.util.UUID

trait ResearchKindsContract extends FunSuite:
  import ResearchWorkflowContract.value

  protected def withWorld[A](use: ResearchWorkflowContract.World => A): A

  private given Creator = Creator.unrecorded

  private def settings: ReviewManagerPolicy.Settings = ReviewManagerPolicy.Settings(
    maxRuns = Count(2),
    rounds = Count(3),
    maxRunsPerArticle = Count(3),
    noProgressRuns = Count(2),
    reopenLimit = Count(2),
    cooldownMinutes = Count(30),
    lowWater = Count(2),
    refillBatch = Count(10),
    staleAfterDays = Count(90),
    staleScanMinutes = Count(60),
    inferFilter = Switch(literal = true),
    extendMinNew = Count(0),
    extendCooldownDays = Count(14),
    roundsCap = Count(5)
  )

  final private class Desk(world: ResearchWorkflowContract.World):
    val managers: ManagerService = world.managers
    val coverage: CoverageService = CoverageService.InMemory(
      CoverageService.Site(world.articles, world.sources, world.search, world.citations, Search.Selection.Most(1000))
    )
    val compiled: CompileArticle.Codecs = ResearchStorage.compileArticle(ApprovalCheckpoint.codec)
    val review = ReviewManagerKind(
      world.articles,
      world.ledgers,
      coverage,
      world.goals,
      world.approvals,
      world.storage.journal,
      compiled,
      ReviewStates,
      RunOptionsParser,
      settings
    )
    val seed = SeedManagerKind(
      world.articles,
      world.goals,
      world.approvals,
      ResearchKindsContract.proposals,
      world.storage.journal,
      compiled,
      CompileSpecs,
      RunOptionsParser,
      SeedManagerKind.Settings(
        maxRuns = Manager.Config.Count(1),
        minSources = Manager.Config.Count(5),
        maxArticles = Manager.Config.Count(6),
        maxGoalDepth = SeedManagerKind.Depth(2),
        maxUnfinishedGoals = AutopilotPolicy.Count(10)
      )
    )
    val site: ManagerKindDefinition.Site = new ManagerKindDefinition.Site:
      def add(added: Manager.Item.Added): Either[Problems, Manager.Item] = managers.add(added)
      def chain(into: Manager.Id, added: Manager.Item.Added): Either[Problems, Manager.Item] =
        managers.add(added.modify(_.key.manager).setTo(into))
      def event(written: Manager.Event.Written): Either[Problems, Manager.Event] = managers.appended(written)
      def approval(id: Approval.Id): Either[Problems, ManagerKindDefinition.Decided] =
        Right(ManagerKindDefinition.Decided.Open)
      def items(manager: Manager.Id, statuses: Set[Manager.Item.Status]): Either[Problems, Vector[Manager.Item]] =
        managers.items(manager, statuses)
      def standing(manager: Manager.Id): Either[Problems, Vector[Manager.Hint]] =
        managers.hints(manager, Manager.Hint.Listed.Live)
      def now: Manager.Time = Manager.Time.at(world.clock)

    def created(id: Manager.Id, kind: ManagerKindDefinition.Kind, goal: Option[Goal.Slug]): Manager =
      goal.foreach(slug =>
        val _ = value(
          world.goalRecords.put(
            slug,
            GoalRecordService.Put(
              Goal.Title("Tin and walls"),
              Goal.Status.Planned,
              None,
              Vector.empty,
              Vector.empty,
              start = None,
              end = None,
              parent = None
            )
          )
        )
      )
      val _ = value(
        managers.create(
          ManagerService.Created(
            id,
            kind,
            goal,
            Manager.State.Active,
            Manager.PauseRuns(literal = false),
            Manager.Config.empty,
            None,
            None
          )
        )
      )
      value(managers.found(id))

    def item(
        manager: Manager,
        kind: ManagerKindDefinition.Item,
        target: Manager.Item.Target,
        state: Manager.Item.State
    ): Manager.Item =
      value(
        managers.add(
          Manager.Item.Added(
            Manager.Item.Key(manager.id, kind, target),
            Manager.Item.Priority.person,
            None,
            state,
            Manager.Item.Origin.Person
          )
        )
      )

  private def target: Manager.Item.Target = Manager.Item.Target("zq-walls")

  test(
    "research kinds: an unknown article is refused; a review of an unfiltered article chains its infer-filter first"
  ):
    withWorld { world =>
      ResearchWorkflowContract.seed(world)
      val desk = Desk(world)
      assert(desk.review.target(ReviewManagerPolicy.review, Manager.Item.Target("zq-nothing")).isLeft)
      assertEquals(value(desk.review.target(ReviewManagerPolicy.review, target)), target)
      val manager = desk.created(Manager.Id("review"), ReviewManagerKind.kind, None)
      val asked = desk.item(manager, ReviewManagerPolicy.review, target, Manager.Item.State.empty)
      value(desk.review.added(manager, asked, desk.site))
      val open = value(desk.managers.items(manager.id, ReviewManagerKind.open))
      assertEquals(open.map(_.kind).toSet, Set(ReviewManagerPolicy.review, ReviewManagerPolicy.inferFilter))
      assert(ResearchKindsContract.waits(value(desk.review.dispatch(manager, asked, desk.site))))
      val infer = open.find(_.kind == ReviewManagerPolicy.inferFilter).getOrElse(fail("no infer-filter item"))
      assertEquals(
        ResearchKindsContract.started(value(desk.review.dispatch(manager, infer, desk.site))).map(_.workflow),
        Some(InferFilter.definition.id)
      )
    }

  test("research kinds: a review starts review-article with fix and its rounds, and its marks record the start"):
    withWorld { world =>
      ResearchWorkflowContract.seed(world)
      val desk = Desk(world)
      val manager = desk.created(Manager.Id("review"), ReviewManagerKind.kind, None)
      val asked = desk.item(manager, ReviewManagerPolicy.review, target, Manager.Item.State.empty)
      val start = ResearchKindsContract
        .started(value(desk.review.dispatch(manager, asked, desk.site)))
        .getOrElse(fail("not started"))
      assertEquals(start.workflow, ReviewArticle.definition.id)
      val options = value(RunOptionsParser.read(start.params))
      assertEquals(options.fix, Some(RunOptions.Switch.On))
      assertEquals(options.rounds, Some(RunOptions.Count(3)))
      assertEquals(value(ReviewStates.marks(start.state)).before, Some(Count(0)))
    }

  test(
    "research kinds: continuation — a master-shaped review state keeps its history and the next run appends one mark"
  ):
    withWorld { world =>
      ResearchWorkflowContract.seed(world)
      val desk = Desk(world)
      val manager = desk.created(Manager.Id("review"), ReviewManagerKind.kind, None)
      val master = Manager.Item.State(
        """{"history":[{"run":"5ff0af60-5425-4755-81ef-b41c4ea4cf5f","before":3,"after":2,"maxReopened":0,"escalated":0,"churn":false,"pairsBefore":null,"pairsAfter":null}],"before":2,"reopened":0,"pairsBefore":null}"""
      )
      val asked = desk.item(manager, ReviewManagerPolicy.review, target, master)
      assertEquals(
        desk.review.marks(asked).map(_.label),
        Vector(
          ManagerKindDefinition.Note("runs"),
          ManagerKindDefinition.Note("open MAJORs"),
          ManagerKindDefinition.Note("open MAJORs at start")
        )
      )
      val run = Id.of[RunJobs.Row](UUID.fromString("00000000-0000-7000-8000-000000000001"))
      val verdict = value(
        desk.review.evaluate(
          manager,
          asked,
          ManagerKindDefinition.Settled(run, ManagerKindDefinition.Settled.Outcome.Done, None),
          desk.site
        )
      )
      val state = ResearchKindsContract.finished(verdict).getOrElse(fail("not converged"))
      val marks = value(ReviewStates.marks(state))
      assertEquals(marks.history.map(_.after), Vector(Count(2), Count(0)))
      assertEquals(
        marks.history.map(_.run).headOption,
        Some(ReviewManagerPolicy.RunMark.Run("5ff0af60-5425-4755-81ef-b41c4ea4cf5f"))
      )
    }

  test(
    "research kinds: continuation — a master-shaped compile spec starts compile-article with its title, kind and filter"
  ):
    withWorld { world =>
      val desk = Desk(world)
      val manager = desk.created(Manager.Id("seed:zq-area"), PlannedCompiles.seed, Some(Goal.Slug("zq-area")))
      val master = Manager.Item.State(
        """{"spec": {"why": "It compares the harbours.", "kind": "concept", "title": "Harbours of Ostia", "filter": {"to": null, "from": null, "tags": ["ports"], "query": "harbour", "places": [], "status": [], "topics": [], "authors": [], "extraQueries": []}}, "history": [], "reopened": 0}"""
      )
      val asked = desk.item(manager, PlannedCompiles.compile, Manager.Item.Target("zq-harbours"), master)
      assertEquals(desk.seed.marks(asked).map(_.text), Vector(ManagerKindDefinition.Note("Harbours of Ostia")))
      val start = ResearchKindsContract
        .started(value(desk.seed.dispatch(manager, asked, desk.site)))
        .getOrElse(fail("not started"))
      assertEquals(start.workflow, CompileArticle.definition.id)
      val options = value(RunOptionsParser.read(start.params))
      assertEquals(options.title, Some(RunOptions.Text("Harbours of Ostia")))
      assertEquals(options.kind, Some(RunOptions.Text("concept")))
      assertEquals(options.query, Some(RunOptions.Text("harbour")))
      assertEquals(options.tags, Some(Vector(RunOptions.Text("ports"))))
      assertEquals(options.chainReview, Some(RunOptions.Switch.Off))
      assert(desk.seed.target(PlannedCompiles.compile, Manager.Item.Target("zq-harbours")).isLeft)
    }

  test("research kinds: a compiled article already written cancels its compile, and a done compile chains its review"):
    withWorld { world =>
      ResearchWorkflowContract.seed(world)
      val desk = Desk(world)
      val _ = desk.created(Manager.Id("review"), ReviewManagerKind.kind, None)
      val manager = desk.created(Manager.Id("seed:zq-area"), PlannedCompiles.seed, Some(Goal.Slug("zq-area")))
      val spec = Manager.Item.State("""{"spec":{"why":"","kind":"concept","title":"The walls","filter":null}}""")
      val asked = desk.item(manager, PlannedCompiles.compile, target, spec)
      assertEquals(
        ResearchKindsContract.settled(value(desk.seed.dispatch(manager, asked, desk.site))),
        Some(Manager.Item.Status.Cancelled)
      )
      value(desk.seed.afterDone(manager, asked, desk.site))
      assertEquals(
        value(desk.managers.items(Manager.Id("review"), ReviewManagerKind.open)).map(item =>
          (item.kind, item.target, item.origin)
        ),
        Vector((ReviewManagerPolicy.review, target, Manager.Item.Origin.Chain))
      )
    }

object ResearchKindsContract:
  def proposals: ApprovalService.Proposals = StoredProposals()

  final case class Started(workflow: WorkflowDefinition.Id, state: Manager.Item.State, params: RunJobs.Document)

  def started(dispatch: ManagerKindDefinition.Dispatch): Option[Started] = dispatch match
    case ManagerKindDefinition.Dispatch.Start(workflow, state, params, _) => Some(Started(workflow, state, params))
    case ManagerKindDefinition.Dispatch.Settle(_, _) | ManagerKindDefinition.Dispatch.PreCheck(_) |
        ManagerKindDefinition.Dispatch.Wait(_) =>
      None

  def waits(dispatch: ManagerKindDefinition.Dispatch): Boolean = dispatch match
    case ManagerKindDefinition.Dispatch.Wait(_) => true
    case ManagerKindDefinition.Dispatch.Start(_, _, _, _) | ManagerKindDefinition.Dispatch.Settle(_, _) |
        ManagerKindDefinition.Dispatch.PreCheck(_) =>
      false

  def settled(dispatch: ManagerKindDefinition.Dispatch): Option[Manager.Item.Status] = dispatch match
    case ManagerKindDefinition.Dispatch.Settle(status, _) => Some(status)
    case ManagerKindDefinition.Dispatch.Start(_, _, _, _) | ManagerKindDefinition.Dispatch.PreCheck(_) |
        ManagerKindDefinition.Dispatch.Wait(_) =>
      None

  def finished(verdict: ManagerKindDefinition.Verdict): Option[Manager.Item.State] = verdict match
    case ManagerKindDefinition.Verdict.Finished(_, state) => Some(state)
    case ManagerKindDefinition.Verdict.Again(_, _, _) | ManagerKindDefinition.Verdict.Stop(_, _, _) |
        ManagerKindDefinition.Verdict.Redo(_) | ManagerKindDefinition.Verdict.Wait(_, _) =>
      None

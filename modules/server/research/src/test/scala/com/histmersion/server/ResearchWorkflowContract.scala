package com.histmersion
package server

import api.research.workflows.FilterAnswer
import domain.automation.agents.{
  AgentDefinition,
  AgentRole,
  Engine,
  Lease,
  RunAdmission,
  RunModels,
  RunOptionsParser,
  RunPrograms,
  RunSelection,
  RunService,
  RunState,
  RunSteps,
  RunToken,
  RunTokens,
  StepTokens,
  ToolName
}
import domain.automation.agents.generation.CanonicalFiles
import domain.automation.approvals.{
  ApprovalService,
  ApprovalSettlement,
  DecisionPolicy,
  DecisionState,
  RunApprovalStore,
  StoredProposals
}
import domain.automation.goals.{GoalRecordService, GoalService}
import domain.automation.managers.ManagerService
import domain.automation.models.{
  Budgets,
  JsonAnswer,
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
  ToolLoop,
  Usage
}
import domain.automation.subjects.{Approval, Proposal}
import domain.automation.worklists.{QueueItem, QueueService}
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.citations.CitationService
import domain.library.search.SearchService
import domain.library.sources.SourceService
import domain.research.articles.{Article, ArticleService, FilterEffect, Slug, WritingService}
import domain.research.articles.review.LedgerService
import domain.research.workflows.{FilterInference, FilterInferrer, InferFilter, ResearchStorage, UnfilteredArticles}
import kernel.{Newtype, Secret}
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import util.database.{SharedMemory, SharedState, SharedTransactor}
import util.jobs.RunJobs
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.{Assertions, FunSuite}

import java.time.Duration
import java.util.Random

import scala.caps.SharedCapability

trait ResearchWorkflowContract extends FunSuite:
  import ResearchWorkflowContract.{*, given}

  protected def withWorld[A](use: World => A): A

  test("infer-filter sends a filter that selects nothing back, proposes the checked one and waits for a person"):
    withWorld { world =>
      seed(world)
      val rig = Rig(world, Vector(empty, passing), automatic = false)
      val (run, result) = rig.started(RunJobs.Dry.No, RunJobs.Specification.empty)
      assertEquals(result.state, RunState.Done)
      assertEquals(rig.calls.get().size, 2)
      assert(
        rig.calls
          .get()
          .lastOption
          .exists(_.messages.exists {
            case Message.User(text)                                    => text.shown.contains("selects nothing")
            case Message.Assistant(_, _) | Message.ToolResult(_, _, _) => false
          })
      )
      assertEquals(rig.names(run), Vector("load", "propose", "propose", "record", "close"))
      val opened = value(world.approvals.snapshot).headOption.getOrElse(fail("approval"))
      assertEquals(opened.state, DecisionState.Open)
      assertEquals(opened.proposed.kind, Approval.Kind("article-filter"))
      assert(opened.creator != Creator.unrecorded)
      value(StoredProposals().read(opened)) match
        case ApprovalService.Content.Subject(Proposal.Filter(filtered)) =>
          assertEquals(filtered.total.shown, "4")
          assertEquals(filtered.citedIn.shown, "2")
          assertEquals(filtered.sample.size, 2)
        case ApprovalService.Content.Subject(
              Proposal.Articles(_) | Proposal.Published(_) | Proposal.Hint(_)
            ) | ApprovalService.Content.Source(_) | ApprovalService.Content.Plan(_) =>
          fail("the approval carries the checked filter")
      assertEquals(value(world.articles.load(slug)).flatMap(_.filter), None)
      val logged = value(world.queues.listed(QueueItem.List.Log))
      assertEquals(logged.size, 1)
      assert(logged.forall(_.text.shown.contains("waits for a person")), logged.map(_.text.shown).mkString)
      assertEquals(
        value(
          world.approvals.decide(opened.id, ApprovalService.Decision.Approve, None)(rig.settlement)(using
            Granted.ResearchWrite(Principal.Local),
            summon[Creator]
          )
        ).state,
        DecisionState.Approved
      )
      assertEquals(
        value(world.articles.load(slug)).flatMap(_.filter).flatMap(_.query),
        Some(Article.Filter.Query("proposed"))
      )
      assertEquals(rig.calls.get().size, 2)
    }

  test("infer-filter with article-filter automatic records the filter at once for a person's run"):
    withWorld { world =>
      seed(world)
      val rig = Rig(world, Vector(passing), automatic = true)
      val (_, result) = rig.started(
        RunJobs.Dry.No,
        RunJobs.Specification.empty.modify(_.origin).setTo(Some(RunJobs.Origin("person")))
      )
      assertEquals(result.state, RunState.Done)
      assertEquals(value(world.approvals.snapshot).map(_.state), Vector(DecisionState.Approved))
      assertEquals(
        value(world.articles.load(slug)).flatMap(_.filter).flatMap(_.query),
        Some(Article.Filter.Query("proposed"))
      )
    }

  test("a dry infer-filter run records the approval it would open and changes no owner"):
    withWorld { world =>
      seed(world)
      val rig = Rig(world, Vector(passing), automatic = true)
      val (run, result) = rig.started(RunJobs.Dry.Yes, RunJobs.Specification.empty)
      assertEquals(result.state, RunState.Done)
      assertEquals(value(world.approvals.snapshot), Vector.empty)
      assertEquals(value(world.articles.load(slug)).flatMap(_.filter), None)
      assertEquals(value(world.queues.listed(QueueItem.List.Log)), Vector.empty)
      val recorded = value(world.storage.journal.attempts(run.row.id)).filter(_.checkpoint.name.shown == "record")
      assert(recorded.exists(_.wouldWrite.nonEmpty))
    }

  test("an article that records a filter already is closed without a model call"):
    withWorld { world =>
      seed(world)
      val _ = value(
        world.writing.patch(
          slug,
          patch(Article.Filter.Query("kept")),
          WritingService.Gate.Lenient,
          summon[Creator]
        )(using Granted.ResearchWrite(Principal.Local))
      )
      val rig = Rig(world, Vector(passing), automatic = false)
      val (run, result) = rig.started(RunJobs.Dry.No, RunJobs.Specification.empty)
      assertEquals(result.state, RunState.Done)
      assertEquals(rig.calls.get().size, 0)
      assertEquals(rig.names(run), Vector("load", "close"))
      assertEquals(value(world.approvals.snapshot), Vector.empty)
    }

  test("on the last round a failing filter proposes nothing, and approving after a person's filter fails"):
    withWorld { world =>
      seed(world)
      val rig = Rig(world, Vector(empty, empty), automatic = false)
      val (_, result) = rig.started(RunJobs.Dry.No, RunJobs.Specification.empty)
      assertEquals(result.state, RunState.Done)
      assertEquals(value(world.approvals.snapshot), Vector.empty)
      assert(value(world.queues.listed(QueueItem.List.Log)).exists(_.text.shown.contains("no filter passed")))
      val second = Rig(world, Vector(passing), automatic = false)
      val _ = second.started(RunJobs.Dry.No, RunJobs.Specification.empty)
      val opened = value(world.approvals.snapshot).headOption.getOrElse(fail("approval"))
      val _ = value(
        world.writing.patch(
          slug,
          patch(Article.Filter.Query("a person's")),
          WritingService.Gate.Lenient,
          summon[Creator]
        )(using Granted.ResearchWrite(Principal.Local))
      )
      val decided = value(
        world.approvals.decide(opened.id, ApprovalService.Decision.Approve, None)(second.settlement)(using
          Granted.ResearchWrite(Principal.Local),
          summon[Creator]
        )
      )
      assertEquals(decided.state, DecisionState.Failed)
      assertEquals(
        value(world.articles.load(slug)).flatMap(_.filter).flatMap(_.query),
        Some(Article.Filter.Query("a person's"))
      )
    }

object ResearchWorkflowContract extends Assertions:
  final case class World(
      storage: RunStorage,
      sources: SourceService,
      articles: ArticleService,
      writing: WritingService,
      search: SearchService,
      approvals: ApprovalService,
      queues: QueueService,
      transaction: SharedTransactor,
      clock: LeaseServiceContract.Moving,
      citations: CitationService,
      ledgers: LedgerService,
      goals: GoalService,
      goalRecords: GoalRecordService,
      managers: ManagerService,
      master: MasterWaitingRuns
  )

  private object Text extends Newtype[String, Pure]:
    def message(text: String): Message.Text = Message.Text.lift.carried(carry(text))

  private given Creator = Creator.unrecorded
  def value[A](answer: Either[Problems, A]): A = answer.fold(problems => fail(problems.toString), identity)

  def slug: Slug = Slug("zq-walls")
  def empty: String = """{"rationale":"","query":null,"topics":[],"tags":[],"extraQueries":[]}"""
  def passing: String =
    """{"rationale":"the sources on the walls","query":"proposed","topics":[],"tags":[],"extraQueries":["towers"]}"""

  def patch(query: Article.Filter.Query): Article.Patch.Asked = Article.Patch.Asked(
    title = None,
    summary = None,
    body = None,
    append = None,
    section = None,
    tags = None,
    regions = None,
    period = None,
    kind = None,
    expected = None,
    filter = Some(
      Article.Filter(
        query = Some(query),
        topics = Vector.empty,
        tags = Vector.empty,
        status = Vector.empty,
        places = Vector.empty,
        authors = Vector.empty,
        from = None,
        to = None,
        extraQueries = Vector.empty
      )
    ),
    reasons = Vector.empty,
    critiques = Vector.empty
  )

  def seed(world: World): Unit =
    Vector(Citekey("zqwall1"), Citekey("zqwall2"), Citekey("zqwall3"), Citekey("zqwall4")).foreach { key =>
      val _ = value(
        world.sources.put(key, ApprovalEffectsContract.source, summon[Creator])(using
          Granted.LibraryWrite(Principal.Local)
        )
      )
    }
    val _ = value(
      world.writing.put(
        slug,
        Article.Put.Asked(
          title = Article.Title("The walls"),
          kind = Article.Kind.Word("concept"),
          body = Article.Body("The walls rose [[zqwall1]] and fell [[zqwall2]].\n"),
          summary = None,
          tags = Vector.empty,
          regions = Vector.empty,
          start = None,
          end = None,
          filter = None,
          reasons = Vector.empty
        ),
        WritingService.Gate.Lenient,
        summon[Creator]
      )(using Granted.ResearchWrite(Principal.Local))
    )

  final class Rig(world: World, answers: Vector[String], automatic: Boolean) extends SharedCapability:
    val calls: SharedState[Vector[ModelTurn.Request]] = SharedState(Vector.empty)
    private val authorizer = Authorizer(new Authorizer.Policy:
      def permits(principal: Principal): Set[Grant.Name] =
        if principal == Principal.Local then Grant.all.map(_.name).toSet else Set.empty)
    private val proposals = StoredProposals()
    val settlement: ApprovalService.Effects = ApprovalSettlement(
      proposals,
      Vector(FilterEffect(proposals, world.articles, world.writing, authorizer)),
      ResearchAnswers()
    )
    private val settings = Live.fixed(
      InferFilter.Settings(
        limits = FilterInference.Limits.bounded(
          minHits = FilterInference.Count(2),
          maxHits = FilterInference.Count(10),
          minCitedShare = FilterInference.Share(0.6)
        ),
        sample = FilterInference.Count(5),
        shown = FilterInference.Count(40),
        excerpt = FilterInference.Count(4000),
        steps = ModelStep
          .Limits(
            ToolLoop.Iteration(3),
            ToolLoop.MaxTokens(1024),
            ModelStep.Retries(1),
            ModelStep.Chars(60000),
            ModelStep.Retry(ModelStep.Chars(60000), ModelStep.Points(20))
          ),
        limit = Duration.ofSeconds(30)
      )
    )
    private val policy = Live.fixed(
      DecisionPolicy(
        automatic = if automatic then Set(Approval.Kind("article-filter")) else Set.empty,
        held = Set.empty,
        authority = Set.empty,
        autoWait = None
      )
    )
    private val ref = ModelRef(ModelRef.Provider("local"), ModelRef.Model("filter-fixture"))
    private val clients = new ModelClients:
      def client(model: ModelRef): Either[Problems, ModelClient] = Right(new ModelClient:
        def ref: ModelRef = model
        def features: Set[ModelClient.Feature] = Set(ModelClient.Feature.Tools)
        def turn(request: ModelTurn.Request): Either[Problems, ModelTurn] =
          val seen = calls.updateAndGet(_ :+ request)
          Right(
            ModelTurn(
              Some(Text.message(answers.lift(seen.size - 1).getOrElse(answers.last))),
              Vector.empty,
              ModelTurn.Stop.EndTurn,
              None,
              ModelTurn.ServedBy("fixture-served")
            )
          ))
      def providers: Either[Problems, Vector[ModelClients.Provider]] = Right(Vector.empty)
      def models(provider: ModelRef.Provider): Either[Problems, Vector[ModelRef]] = Right(Vector(ref))
      def doctor(model: ModelRef, reach: ModelClients.Reach): Either[Problems, ModelClients.Doctor] =
        Right(ModelClients.Doctor(model, Vector.empty, Vector.empty))
    private val codecs = ResearchStorage.inferFilter
    private val owner = UnfilteredArticles(
      settings,
      world.articles,
      world.sources,
      world.search,
      world.approvals,
      proposals,
      settlement,
      policy,
      world.queues,
      authorizer,
      world.clock
    )
    private val program = InferFilter(
      owner,
      FilterInferrer(
        owner,
        value(
          CanonicalFiles.bundledSource(AgentDefinition.bundled.flatMap(_.tools).distinct, AgentRole.values.toVector)
        ),
        FilterInferrer.answer(JsonAnswer.of[FilterAnswer](FilterInferrer.shape)),
        codecs,
        settings,
        new FilterInferrer.Selection:
          def forRun(record: RunService.Record, role: AgentRole): Either[RunSteps.Halt, ModelRef] = Right(ref)
      ),
      codecs
    )
    private val spending = new ReservingClients.Settings:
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
          value(Price.Spec.prices(Price.Spec("filter-fixture=0/0"))),
          PlanPool.Logins.plans
        )
      )
    private val composition =
      TestResearchComposition(TestResearchDefaults.bundled, Vector.empty, TestResearchDefaults.owner)
    private val registry: AgentRegistry^ = composition.agentRegistryWith(None)
    private val programs = RunPrograms(
      Vector(program),
      new RunPrograms.Principals:
        def starter(record: RunService.Record): Either[Problems, Principal] = Right(Principal.Local)
      ,
      registry.contributions,
      authorizer,
      StepTokens(
        RunTokens(world.clock, Random(73L), SharedState(Vector.empty)),
        authorizer,
        RunToken.Grace.of(Duration.ofSeconds(60))
      ),
      new RunPrograms.Clients:
        def forRun(record: RunService.Record): Either[Problems, ModelClients] = Right(clients)
      ,
      spending,
      new RunModels.Whole:
        def request(
            definition: AgentDefinition.Name,
            known: Vector[ToolName],
            offered: Vector[ToolName],
            token: Secret[RunToken.Text]
        ): ModelStep = ModelStep(None, known, Vector.empty, None, None)
      ,
      limits = Live.fixed(settings.current.steps),
      admission = RunAdmission.open,
      selection = RunSelection.single,
      options = Some(RunOptionsParser)
    )
    val engine: Engine = Engine(
      world.storage.runs,
      world.storage.journal,
      world.storage.leases,
      programs,
      world.clock,
      SharedMemory(),
      RunErrors(ResearchAnswers(), RunServiceContract.ids(world.clock), EnrichmentWording()),
      RunSupervisorFixture.watchdog,
      approvals = Some(RunApprovalStore(world.approvals))
    )
    val lease: Lease =
      value(world.storage.leases.takeOver(Lease.Name.agents, Lease.Owner("filter:1"), Lease.Ttl(300L)))

    def started(dry: RunJobs.Dry, specification: RunJobs.Specification): (RunService.Record, RunService.Record) =
      val queued = value(
        engine.start(
          lease,
          RunService.Request(
            RunJobs.Pipeline("infer-filter"),
            RunJobs.Target.lift.carried(slug),
            RunJobs.Document("{}"),
            dry,
            starter = Some(Principal.Local),
            specification = specification
          )
        )
      )
      (queued, value(engine.execute(lease, queued.row.id)))

    def names(run: RunService.Record): Vector[String] =
      value(world.storage.journal.attempts(run.row.id)).map(_.checkpoint.name.shown)

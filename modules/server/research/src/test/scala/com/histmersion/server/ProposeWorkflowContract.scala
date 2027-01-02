package com.histmersion
package server

import api.research.workflows.ArticlesAnswer
import domain.automation.agents.{
  AgentDefinition,
  AgentRole,
  Checkpoint,
  Engine,
  JsonCheckpoint,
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
  StepAttempt,
  StepState,
  StepTokens,
  ToolName
}
import domain.automation.agents.generation.CanonicalFiles
import domain.automation.approvals.{ApprovalService, DecisionState, RunApprovalStore, StoredProposals}
import domain.automation.goals.GoalRecordService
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
import domain.automation.subjects.{Approval, Goal, Proposal, Subject}
import domain.automation.worklists.QueueItem
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.{Principal, SystemRole}
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.sources.{Put, Source}
import domain.research.articles.{Article, Slug, WritingService}
import domain.research.workflows.{
  AreaPlanner,
  ArticlePlanning,
  FilterInferrer,
  PlannedAreas,
  ProposeArticles,
  ResearchStorage,
  ReviewPanelist
}
import kernel.{Newtype, Secret}
import kernel.boundary.text.Show.shown
import util.database.{SharedMemory, SharedState}
import util.jobs.RunJobs
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.Duration
import java.util.Random

import scala.caps.SharedCapability

trait ProposeWorkflowContract extends FunSuite:
  import ProposeWorkflowContract.*

  protected def withWorld[A](use: ResearchWorkflowContract.World => A): A

  test("propose-articles keeps the article that is new, drops the taken, thin and overlapping ones, opens a plan"):
    withWorld { world =>
      seed(world)
      val rig = Rig(world, Vector(mixed))
      val (run, done) = rig.started(RunJobs.Dry.No)
      assertEquals(done.state, RunState.Done, done.row.observed.toString)
      assertEquals(rig.names(run), Vector("load", "propose", "record", "close"))
      val opened = value(world.approvals.snapshot).headOption.getOrElse(fail("approval"))
      assertEquals(opened.proposed.kind, Approval.Kind("article-plan"))
      assertEquals(opened.proposed.subject, Subject("zq-area"))
      assertEquals(opened.state, DecisionState.Open)
      value(StoredProposals().read(opened)) match
        case ApprovalService.Content.Subject(Proposal.Articles(plan)) =>
          assertEquals(plan.articles.map(_.slug), Vector(Subject("zq-walls")))
          assertEquals(plan.articles.map(_.hits.shown), Vector("3"))
          assertEquals(plan.dropped.size, 3)
          assert(plan.dropped.exists(_.text.shown.contains("the slug is taken")), plan.dropped.toString)
          assert(plan.dropped.exists(_.text.shown.contains("fewer than 3")), plan.dropped.toString)
          assert(plan.dropped.exists(_.text.shown.contains("[[zq-tin]]'s")), plan.dropped.toString)
        case ApprovalService.Content.Subject(
              Proposal.Filter(_) | Proposal.Published(_) | Proposal.Hint(_)
            ) | ApprovalService.Content.Source(_) | ApprovalService.Content.Plan(_) =>
          fail("the approval carries the plan")
      val logged = value(world.queues.listed(QueueItem.List.Log)).map(_.text.shown)
      assert(
        logged.exists(_.startsWith("propose-articles zq-area: 1 article proposed, 3 dropped — approval ")),
        logged.mkString("\n")
      )
      assert(
        rig.asked.get().headOption.exists(_.tools.map(_.name).contains(ToolName("search"))),
        rig.asked.get().map(_.tools.map(_.name)).toString
      )
    }

  test("a seed manager's propose run, as research-kinds under the shipped policy, reads and opens its plan"):
    withWorld { world =>
      seed(world)
      val rig = Rig(world, Vector(mixed), starter = Principal.System(SystemRole.ResearchKinds))
      val (run, done) = rig.started(RunJobs.Dry.No)
      assertEquals(run.row.starter, Some(Principal.System(SystemRole.ResearchKinds)))
      assertEquals(done.state, RunState.Done, done.row.observed.toString)
      assertEquals(rig.names(run), Vector("load", "propose", "record", "close"))
      assertEquals(value(world.approvals.snapshot).map(_.proposed.kind), Vector(Approval.Kind("article-plan")))
    }

  test("a plan that nothing survives goes back with the reasons; on the last round no approval is opened"):
    withWorld { world =>
      seed(world)
      val rig = Rig(world, Vector(rejected, rejected))
      val (_, done) = rig.started(RunJobs.Dry.No)
      assertEquals(done.state, RunState.Done)
      assertEquals(rig.asked.get().size, 2)
      assert(
        rig.asked
          .get()
          .lastOption
          .exists(_.messages.exists {
            case Message.User(text)                                    => text.shown.contains("passed the checks")
            case Message.Assistant(_, _) | Message.ToolResult(_, _, _) => false
          })
      )
      assertEquals(value(world.approvals.snapshot), Vector.empty)
      val logged = value(world.queues.listed(QueueItem.List.Log)).map(_.text.shown)
      assert(logged.exists(_.contains("nothing survived the checks")), logged.mkString("\n"))
    }

  test("a dry propose-articles run opens no approval, logs nothing and keeps what it would write"):
    withWorld { world =>
      seed(world)
      val rig = Rig(world, Vector(mixed))
      val (run, done) = rig.started(RunJobs.Dry.Yes)
      assertEquals(done.state, RunState.Done)
      assertEquals(value(world.approvals.snapshot), Vector.empty)
      assertEquals(value(world.queues.listed(QueueItem.List.Log)), Vector.empty)
      val record = value(world.storage.journal.attempts(run.row.id)).filter(_.checkpoint.name.shown == "record")
      assert(record.exists(_.wouldWrite.nonEmpty))
    }

  test("a master propose-articles run stopped after propose opens its plan with no model call"):
    withWorld { world =>
      seed(world)
      val rig = Rig(world, Vector.empty)
      val run = rig.paused(masterSteps)
      val done = rig.resumed(run)
      assertEquals(done.state, RunState.Done, done.row.observed.toString)
      assertEquals(rig.asked.get(), Vector.empty)
      assertEquals(rig.seqs(run), Vector(1, 2, 3, 4))
      val opened = value(world.approvals.snapshot).headOption.getOrElse(fail("approval"))
      value(StoredProposals().read(opened)) match
        case ApprovalService.Content.Subject(Proposal.Articles(plan)) =>
          assertEquals(plan.articles.map(_.slug), Vector(Subject("zq-walls")))
          assertEquals(plan.dropped.map(_.text.shown), Vector("'zq-tin': the slug is taken", "an old plain reason"))
        case ApprovalService.Content.Subject(
              Proposal.Filter(_) | Proposal.Published(_) | Proposal.Hint(_)
            ) | ApprovalService.Content.Source(_) | ApprovalService.Content.Plan(_) =>
          fail("the approval carries the plan")
    }

object ProposeWorkflowContract:
  private given Creator = Creator.unrecorded
  def value[A](answer: Either[Problems, A]): A = ResearchWorkflowContract.value(answer)

  private object Typed extends Newtype[String, Pure]:
    def of(text: String): T = carry(text)

  private def article(planned: (String, String)): String =
    val (slug, topic) = planned
    s"""{"slug":"$slug","title":"About $slug","kind":"concept","query":null,"topics":["$topic"],"tags":[],""" +
      s""""why":"it is new"}"""

  def mixed: String =
    s"""{"rationale":"the area's walls and tin","articles":[${article("zq-walls" -> "zqwall")},""" +
      s"""${article("zq-tin" -> "zqwall")},${article("zq-thin" -> "zqnothing")},${article(
          "zq-tin-again" -> "zqtin"
        )}]}"""

  def rejected: String =
    s"""{"rationale":"only tin","articles":[${article("zq-tin-again" -> "zqtin")}]}"""

  private def source(topic: String): Put =
    ApprovalEffectsContract.source
      .modify(_.status)
      .setTo(Some(Source.Status.Current))
      .modify(_.topics)
      .setTo(Vector(Source.Topic.lift.carried(Typed.of(topic))))

  def seed(world: ResearchWorkflowContract.World): Unit =
    (Vector(Citekey("zq2019_tin"), Citekey("zq2020_tin"), Citekey("zq2021_tin")).map(_ -> "zqtin") ++
      Vector(Citekey("zq2019_wall"), Citekey("zq2020_wall"), Citekey("zq2021_wall")).map(_ -> "zqwall")).foreach {
      (key, topic) =>
        val _ = value(
          world.sources.put(key, source(topic), summon[Creator])(using
            Granted.LibraryWrite(Principal.Local)
          )
        )
    }
    val _ = value(
      world.writing.put(
        Slug("zq-tin"),
        Article.Put.Asked(
          title = Article.Title("Tin"),
          kind = Article.Kind.Word("concept"),
          body = Article.Body("Tin came by sea [[zq2019_tin]]."),
          summary = None,
          tags = Vector.empty,
          regions = Vector.empty,
          start = None,
          end = None,
          filter = Some(
            Article.Filter(
              query = None,
              topics = Vector(Article.Filter.Topic("zqtin")),
              tags = Vector.empty,
              status = Vector.empty,
              places = Vector.empty,
              authors = Vector.empty,
              from = None,
              to = None,
              extraQueries = Vector.empty
            )
          ),
          reasons = Vector.empty
        ),
        WritingService.Gate.Lenient,
        summon[Creator]
      )(using Granted.ResearchWrite(Principal.Local))
    )
    val _ = value(
      world.goalRecords.put(
        Goal.Slug("zq-area"),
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
    val _ = value(world.goalRecords.link(Goal.Slug("zq-area"), Goal.Link.Kind.Article, Subject("zq-tin"), None))

  final case class Seeded(name: Checkpoint.Name, document: Checkpoint.Output)

  private def output(document: String): Checkpoint.Output = Checkpoint.Output.lift.carried(Typed.of(document))

  private def filter(topic: String): String =
    s"""{"to":null,"from":null,"tags":[],"query":null,"places":[],"status":[],"topics":["$topic"],"authors":[],""" +
      """"extraQueries":[]}"""

  def masterSteps: Vector[Seeded] = Vector(
    Seeded(
      Checkpoint.Name("load"),
      output(
        """{"slug":"zq-area","title":"Tin and walls","notes":null,"tags":[],"regions":[],"periodStart":null,""" +
          s""""periodEnd":null,"articles":[{"slug":"zq-tin","title":"Tin","filter":${filter("zqtin")},""" +
          """"cited":["zq2019_tin"]}],"queries":[],"topics":["zqtin","zqwall"],"tags0":[]}"""
      )
    ),
    Seeded(
      Checkpoint.Name("propose"),
      output(
        """{"goal":"zq-area","rationale":"the walls","articles":[{"slug":"zq-walls","title":"About walls",""" +
          s""""kind":"concept","filter":${filter("zqwall")},"why":"it is new","hits":3,"overlap":0.0,""" +
          """"overlapWith":null}],"dropped":[{"group":"Content","case":"Proposal","data":{"at":"'zq-tin'",""" +
          """"rule":"SlugFree"},"text":"'zq-tin': the slug is taken"},"an old plain reason"]}"""
      )
    )
  )

  final class Rig(
      world: ResearchWorkflowContract.World,
      answers: Vector[String],
      starter: Principal = Principal.Local
  ) extends SharedCapability:
    val asked: SharedState[Vector[ModelTurn.Request]] = SharedState(Vector.empty)
    private val authorizer = ShippedPolicy.authorizer
    private val settings = Live.fixed(
      ProposeArticles.Settings(
        maxArticles = ArticlePlanning.Count(6),
        minSources = ArticlePlanning.Count(3),
        maxOverlap = ArticlePlanning.Share(0.5),
        vocabulary = ArticlePlanning.Count(40),
        overlapSources = ArticlePlanning.Count(1000),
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
    private val ref = ModelRef(ModelRef.Provider("local"), ModelRef.Model("plan-fixture"))
    private val clients = new ModelClients:
      def client(model: ModelRef): Either[Problems, ModelClient] = Right(new ModelClient:
        def ref: ModelRef = model
        def features: Set[ModelClient.Feature] = Set(ModelClient.Feature.Tools)
        def turn(request: ModelTurn.Request): Either[Problems, ModelTurn] =
          val seen = asked.updateAndGet(_ :+ request)
          Right(
            ModelTurn(
              Some(
                Message.Text.lift.carried(
                  Typed.of(answers.lift(seen.size - 1).orElse(answers.lastOption).getOrElse("{}"))
                )
              ),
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
    private val codecs = ResearchStorage.proposeArticles
    private val program = ProposeArticles(
      PlannedAreas(
        settings,
        PlannedAreas.Site(
          world.goals,
          world.articles,
          world.sources,
          world.search,
          world.approvals,
          StoredProposals(),
          world.queues,
          authorizer
        ),
        ProposeArticles.Planned.none,
        world.clock
      ),
      AreaPlanner(
        value(
          CanonicalFiles.bundledSource(AgentDefinition.bundled.flatMap(_.tools).distinct, AgentRole.values.toVector)
        ),
        JsonAnswer.of[ArticlesAnswer.Plan](ReviewPanelist.shape[ArticlesAnswer.Plan]),
        JsonCheckpoint.of[ArticlesAnswer.Plan],
        codecs,
        settings,
        new FilterInferrer.Selection:
          def forRun(record: RunService.Record, role: AgentRole): Either[RunSteps.Halt, ModelRef] = Right(ref)
        ,
        RunOptionsParser,
        AreaPlanner.Site(world.articles, world.search, authorizer)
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
          value(Price.Spec.prices(Price.Spec("plan-fixture=0/0"))),
          PlanPool.Logins.plans
        )
      )
    private val composition =
      TestResearchComposition(TestResearchDefaults.bundled, Vector.empty, TestResearchDefaults.owner)
    private val registry: AgentRegistry^ = composition.agentRegistryWith(None)
    private val programs = RunPrograms(
      Vector(program),
      new RunPrograms.Principals:
        def starter(record: RunService.Record): Either[Problems, Principal] =
          Right(record.row.starter.getOrElse(Principal.Local))
      ,
      registry.contributions,
      authorizer,
      StepTokens(
        RunTokens(world.clock, Random(89L), SharedState(Vector.empty)),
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
      value(world.storage.leases.takeOver(Lease.Name.agents, Lease.Owner("propose:1"), Lease.Ttl(300L)))

    private def queued(dry: RunJobs.Dry): RunService.Record =
      value(
        engine.start(
          lease,
          RunService.Request(
            RunJobs.Pipeline("propose-articles"),
            RunJobs.Target("zq-area"),
            RunJobs.Document("{}"),
            dry,
            starter = Some(starter)
          )
        )
      )

    def started(dry: RunJobs.Dry): (RunService.Record, RunService.Record) =
      val run = queued(dry)
      (run, value(engine.execute(lease, run.row.id)))

    def paused(seeded: Vector[Seeded]): RunService.Record =
      val run = queued(RunJobs.Dry.No)
      val running =
        value(world.storage.runs.transition(lease, run.row.id, expected = RunState.Queued, to = RunState.Running))
      seeded.zipWithIndex.foreach { (step, index) =>
        val _ = value(
          world.storage.journal.record(
            lease,
            StepAttempt(
              run = running.row.id,
              checkpoint = Checkpoint(
                Checkpoint.Seq.lift.carried(Count.of(index + 1)),
                step.name,
                StepState.Done,
                step.document
              ),
              attempt = StepState.Attempt(1),
              kind = if step.name.shown == "propose" then StepAttempt.Kind.Model else StepAttempt.Kind.Code,
              model = None,
              actualModel = None,
              usage = Usage.none,
              cost = Price.Usd.none,
              error = None,
              started = RunJobs.Stamp.now(world.clock),
              finished = RunJobs.Stamp.now(world.clock),
              wouldWrite = None,
              firstCallTokens = None,
              turns = None,
              trace = Vector.empty
            )
          )
        )
      }
      val _ = value(world.storage.runs.transition(lease, run.row.id, expected = RunState.Running, to = RunState.Paused))
      value(world.storage.runs.transition(lease, run.row.id, expected = RunState.Paused, to = RunState.Queued))

    def resumed(run: RunService.Record): RunService.Record = value(engine.execute(lease, run.row.id))

    def names(run: RunService.Record): Vector[String] = done(run).map(_.checkpoint.name.shown)

    def seqs(run: RunService.Record): Vector[Int] = done(run).map(attempt => Count.number(attempt.checkpoint.seq))

    private def done(run: RunService.Record): Vector[StepAttempt] =
      value(world.storage.journal.attempts(run.row.id))
        .filter(_.checkpoint.state == StepState.Done)
        .sortBy(attempt => Count.number(attempt.checkpoint.seq))

  private object Count extends Newtype[Int, Pure]:
    def of(number: Int): T = carry(number)
    def number(seq: Checkpoint.Seq): Int = unwrap(lift.carried(seq))

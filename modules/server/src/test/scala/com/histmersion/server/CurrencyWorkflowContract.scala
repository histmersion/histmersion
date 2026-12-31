package com.histmersion
package server

import domain.automation.agents.{
  AgentDefinition,
  Checkpoint,
  Engine,
  Lease,
  RunApprovals,
  RunProgram,
  RunService,
  RunState,
  RunSteps,
  StepAttempt,
  StepState,
  ToolName
}
import domain.automation.approvals.{ApprovalService, DecisionPolicy, StoredProposals}
import domain.automation.goals.{GoalPlanService, GoalRecordService, GoalService, StoredGoal}
import domain.automation.models.{ModelRef, Price, ToolLoop, Usage}
import domain.automation.subjects.{AgentRun, Goal, OpenWork, Subject}
import domain.automation.worklists.{QueueItem, QueueService}
import domain.catalogue.gazetteer.{Gazetteer, GazetteerService, Geocode}
import domain.catalogue.places.PlaceService
import domain.catalogue.places.{FindingPlacements, FindingPlaces, Place}
import domain.kernel.creator.Creator
import domain.kernel.grant.{Granted, Permission}
import domain.kernel.principal.{Principal, SystemRole}
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.acquisition.{
  Assessment,
  AssessmentService,
  CandidateService,
  Deposited,
  Discovery,
  Followup,
  Retraction,
  Scholarly,
  Sweeping,
  Wikirefs,
  Work,
  Worklist,
  WorklistService
}
import domain.library.citations.{Articles, CitationService, Cited}
import domain.library.findings.{Finding, FindingService}
import domain.library.search.SearchService
import domain.library.sources.{Patch, Source, SourceService}
import domain.library.workflows.{CurrencyCheck, CurrencyServices, CurrencyUpstream, GoalPlanWorks, WorkflowStorage}
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import util.database.{Savepoints, SharedState, SharedTransactor}
import util.jobs.{JobService, RunJobs}
import util.nonempty.NonEmptyVector
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.Duration

abstract class CurrencyWorkflowContract extends FunSuite:
  import CurrencyWorkflowContract.*

  protected def withWorld[A](use: World => A): A
  private given Creator = Creator.unrecorded
  private inline given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
  private def value[A](answer: Either[Problems, A]): A = answer.fold(problems => fail(problems.toString), identity)

  RuntimeWorkflowReplay.Scenario.values.foreach { scenario =>
    test("registered enrichment runtime model handoff: " + scenario.toString):
      withWorld(world => RuntimeWorkflowReplay.verify(world, scenario))
  }

  test("the original enrichment input executes its metered tool turn, quote retry and geocoding"):
    withWorld(world => OriginalEnrichmentReplay(world).verify())

  test("a refused source publication rolls back its finding and materialized place link together"):
    withWorld { world =>
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      seed(world)
      val id = Place.Id("zq-rollback")
      val name = Place.Name.Value("Synthetic rollback harbour")
      val point = Place.Point(Place.Lat(36.1), Place.Lon(31.4))
      val _ = value(
        world.places.add(
          Place.Add(
            id,
            Place.Label("Synthetic rollback harbour"),
            Place.Kind("site"),
            point,
            Place.Source("manual"),
            Vector(name),
            None,
            None
          )
        )
      )
      val before = value(world.sources.get(old))
      val original = value(world.sources.findings(old))
      val input = Finding.Input(
        Finding.Claim("The synthetic ship reached the harbour."),
        Some(Finding.Region("Synthetic rollback harbour")),
        None,
        None,
        None,
        Vector.empty,
        Some(Finding.Confidence.High),
        None
      )
      val patch = Patch.empty.modify(_.findings).setTo(Some(Patch.Findings(Vector(input), Vector.empty, None)))
      val refused: Problems = NonEmptyVector.one(Engine.Refused.Interrupted)
      val result = world.transaction.atomically {
        world.sources.patch(old, patch, summon[Creator]).flatMap { source =>
          val finding = value(world.sources.findings(old)).last
          world.placements
            .replaced(
              FindingPlaces.Source(
                source.uid,
                FindingPlaces.Source.Key.lift.carried(source.citekey),
                Vector(
                  FindingPlaces
                    .Finding(FindingPlaces.Finding.Id.lift.carried(finding.id), Some(name), None, Some(point))
                )
              )
            )
            .flatMap { _ =>
              assertEquals(value(world.places.get(id, None)).findings, Place.Hit.Findings(1))
              Left(refused)
            }
        }
      }
      assertEquals(result, Left(refused))
      assertEquals(value(world.sources.get(old)), before)
      assertEquals(value(world.sources.findings(old)), original)
      assertEquals(value(world.places.get(id, None)).findings, Place.Hit.Findings(0))
    }

  private def seed(world: World): Unit =
    Vector(old -> oldDoi, reply -> replyDoi).foreach { (key, doi) =>
      val _ = value(
        world.sources.put(
          key,
          ApprovalEffectsContract.source.modify(_.doi).setTo(Some(Source.Doi.lift.carried(doi))),
          Creator.unrecorded
        )
      )
    }
    val _ = value(
      world.records.put(
        goal,
        GoalRecordService.Put(
          Goal.Title("A synthetic claim"),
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
    val _ = value(world.records.link(goal, Goal.Link.Kind.Source, Subject.lift.carried(old), None))

  private def started(
      world: World,
      dry: RunJobs.Dry,
      starter: Principal = Principal.Local
  ): (Lease, RunService.Record) =
    val lease = value(world.storage.leases.takeOver(Lease.Name.agents, Lease.Owner("currency:1"), Lease.Ttl(300L)))
    val queued = value(
      world.storage.runs.start(
        lease,
        RunService.Request(
          pipeline = RunJobs.Pipeline("currency-check"),
          target = RunJobs.Target.lift.carried(goal),
          params = RunJobs.Document("{}"),
          dry = dry,
          starter = Some(starter)
        )
      )
    )
    lease -> value(
      world.storage.runs.transition(lease, queued.row.id, expected = RunState.Queued, to = RunState.Running)
    )

  private def execute(world: World, program: CurrencyCheck, lease: Lease, run: RunService.Record): Unit =
    val steps = RunSteps(
      run,
      lease,
      world.storage.runs,
      world.storage.journal,
      world.storage.leases,
      world.clock,
      SharedState(Checkpoint.Seq.first),
      RunErrors(ServerAnswers(), RunServiceContract.ids(world.clock), EnrichmentWording())
    )
    assertEquals(program.run(run, steps, noModels), Right(()))

  test("currency writes actual owner rows once and replays four checkpoints without upstream or model calls"):
    withWorld { world =>
      seed(world)
      val upstream = Scripted()
      val program = contributed(world, upstream)
      val (lease, run) = started(world, RunJobs.Dry.No)
      execute(world, program, lease, run)
      assertEquals(value(world.sources.get(old)).status, Source.Status.Retracted)
      assertEquals(value(world.assessments.recorded(old)).map(_.record.verdict), Some(Assessment.Verdict.Retracted))
      val items = value(world.worklist.list(Worklist.Scope.All))
      assertEquals(items.size, 1)
      assertEquals(items.headOption.map(_.creator), Some(CurrencyCheck.creator))
      assertEquals(value(world.approvals.snapshot).size, 1)
      assert(value(world.approvals.snapshot).forall(_.creator == CurrencyCheck.creator))
      assertEquals(value(world.queues.listed(QueueItem.List.Log)).size, 1)
      val storedGoal = value(world.goals.snapshot).goals.find(_.goal.slug == goal).getOrElse(fail("goal"))
      assertEquals(storedGoal.links.count(_.kind == Goal.Link.Kind.QueueItem), 1)
      val before = upstream.calls.get()
      assertEquals(before, Vector("updates", "work", "work", "citing"))
      val attempts = value(world.storage.journal.attempts(run.row.id))
      assertEquals(
        attempts.map(_.checkpoint.name),
        Vector(
          Checkpoint.Name("load"),
          Checkpoint.Name("assess"),
          Checkpoint.Name("followups"),
          Checkpoint.Name("close")
        )
      )
      execute(world, program, lease, run)
      assertEquals(upstream.calls.get(), before)
      assertEquals(value(world.storage.journal.attempts(run.row.id)), attempts)
      assertEquals(value(world.worklist.list(Worklist.Scope.All)), items)
      assertEquals(value(world.queues.listed(QueueItem.List.Log)).size, 1)
      assertEquals(value(world.storage.runs.found(run.row.id)).row.observed.warnings.size, 2)
    }

  test("H1: a watch manager's currency run, as library-housework under the shipped policy, writes its owner rows"):
    withWorld { world =>
      seed(world)
      val program = contributed(world, Scripted())
      val (lease, run) = started(world, RunJobs.Dry.No, Principal.System(SystemRole.LibraryHousework))
      execute(world, program, lease, run)
      assertEquals(value(world.sources.get(old)).status, Source.Status.Retracted)
      assertEquals(value(world.worklist.list(Worklist.Scope.All)).size, 1)
      assertEquals(value(world.approvals.snapshot).size, 1)
    }

  test("H1: the same run as the managers' supervisor role is refused at its first write"):
    withWorld { world =>
      seed(world)
      val program = contributed(world, Scripted())
      val (lease, run) = started(world, RunJobs.Dry.No, Principal.System(SystemRole.Managers))
      val steps = RunSteps(
        run,
        lease,
        world.storage.runs,
        world.storage.journal,
        world.storage.leases,
        world.clock,
        SharedState(Checkpoint.Seq.first),
        RunErrors(ServerAnswers(), RunServiceContract.ids(world.clock), EnrichmentWording())
      )
      assert(program.run(run, steps, noModels).isLeft)
      assertEquals(value(world.sources.get(old)).status, Source.Status.Unassessed)
    }

  test("a master currency run paused after assess continues at followups without assessing again"):
    withWorld { world =>
      seed(world)
      val upstream = Scripted()
      val program = contributed(world, upstream)
      val (lease, run) = started(world, RunJobs.Dry.No)
      val before = value(world.sources.get(old)).status
      Vector(
        Checkpoint(
          Checkpoint.Seq.first,
          Checkpoint.Name("load"),
          StepState.Done,
          Checkpoint.Output("""[{"citekey":"zqold2000_claim","doi":"10.5555/zq.claim"}]""")
        ),
        Checkpoint(
          Checkpoint.Seq.after(Checkpoint.Seq.first),
          Checkpoint.Name("assess"),
          StepState.Done,
          Checkpoint.Output("""{"checked":1,"retracted":["zqold2000_claim"]}""")
        )
      ).foreach(checkpoint =>
        value(
          world.storage.journal.record(
            lease,
            StepAttempt(
              run = run.row.id,
              checkpoint = checkpoint,
              attempt = StepState.Attempt(1),
              kind = StepAttempt.Kind.Code,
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
      )
      execute(world, program, lease, run)
      assert(!upstream.calls.get().contains("updates"), upstream.calls.get().toString)
      assertEquals(value(world.sources.get(old)).status, before)
      assertEquals(
        value(world.storage.journal.attempts(run.row.id)).map(_.checkpoint.name),
        Vector(
          Checkpoint.Name("load"),
          Checkpoint.Name("assess"),
          Checkpoint.Name("followups"),
          Checkpoint.Name("close")
        )
      )
    }

  test("dry currency reports retraction and would-write payloads while every owner remains unchanged"):
    withWorld { world =>
      seed(world)
      val program = contributed(world, Scripted())
      val (lease, run) = started(world, RunJobs.Dry.Yes)
      execute(world, program, lease, run)
      assertEquals(value(world.sources.get(old)).status, Source.Status.Unassessed)
      assertEquals(value(world.assessments.recorded(old)), None)
      assertEquals(value(world.worklist.list(Worklist.Scope.All)), Vector.empty)
      assertEquals(value(world.approvals.snapshot), Vector.empty)
      assertEquals(value(world.queues.listed(QueueItem.List.Log)), Vector.empty)
      assertEquals(value(world.goals.snapshot).goals.flatMap(_.links).count(_.kind == Goal.Link.Kind.QueueItem), 0)
      val attempts = value(world.storage.journal.attempts(run.row.id))
      assertEquals(attempts.count(_.wouldWrite.nonEmpty), 3)
      assertEquals(value(world.storage.runs.found(run.row.id)).row.observed.warnings.size, 1)
      assert(
        value(world.storage.runs.found(run.row.id)).row.observed.progress
          .exists(_.shown.contains("1 edge(s) proposed, 1 paper(s) queued"))
      )
    }

  private def plans(world: World): GoalPlanService =
    val authorizer = Authorizer(new Authorizer.Policy:
      def permits(principal: Principal): Set[Grant.Name] =
        if principal == Principal.Local then Grant.all.map(_.name).toSet else Set.empty)
    GoalPlanService(
      world.transaction,
      world.goals,
      world.records,
      GoalPlanWorks(world.sources, world.worklist, world.records, authorizer),
      world.clock
    )

  test("goal planning validates, waits for approval and resumes its real owner effects without a model lookup"):
    withWorld(world => GoalWorkflowReplay.verify(world, RunJobs.Dry.No))

  test("dry goal planning retains checkpoints while leaving approvals and goal owners untouched"):
    withWorld(world => GoalWorkflowReplay.verify(world, RunJobs.Dry.Yes))

  test("a master goal plan paused after propose verifies, waits for approval and applies without a model call"):
    withWorld(world => GoalWorkflowReplay.verify(world, RunJobs.Dry.No, GoalWorkflowReplay.Start.MasterPaused))

  test("L1: a goal plan waiting on master's open approval, approved on next, applies once without a model call"):
    withWorld(world => GoalWorkflowReplay.resumeWaitingByMaster(world, MasterWaitingRuns.Stop.Open))

  test("L1: a goal plan waiting on master's open approval, rejected on next, closes without creating anything"):
    withWorld(world =>
      GoalWorkflowReplay.resumeWaitingByMaster(world, MasterWaitingRuns.Stop.Open, ApprovalService.Decision.Reject)
    )

  test("L1: a goal plan master approved while its run still waited applies on next with master's note"):
    withWorld(world =>
      GoalWorkflowReplay.resumeWaitingByMaster(
        world,
        MasterWaitingRuns.Stop.Decided(ApprovalService.Decision.Approve, ApprovalService.Note("good plan"))
      )
    )

  test("L1: a goal plan master approved and re-queued applies on next once"):
    withWorld(world =>
      GoalWorkflowReplay.resumeWaitingByMaster(
        world,
        MasterWaitingRuns.Stop.Woken(ApprovalService.Decision.Approve, ApprovalService.Note("go"))
      )
    )

  test("L1: a goal plan master rejected and re-queued closes on next without creating anything"):
    withWorld(world =>
      GoalWorkflowReplay.resumeWaitingByMaster(
        world,
        MasterWaitingRuns.Stop.Woken(ApprovalService.Decision.Reject, ApprovalService.Note("not now"))
      )
    )

  test("a seed manager's plan-goal run, as research-kinds under the shipped policy, plans, waits and applies"):
    withWorld(world => GoalWorkflowReplay.verify(world, RunJobs.Dry.No, GoalWorkflowReplay.Start.Managed))

  test("auto enrichment serializes competing imports, preserves authority and reports a refused preflight"):
    withWorld(AutoEnrichmentReplay.verify)

  Vector(
    "enrich-source restores accepted models and applies the actual owner writes once" -> EnrichWorkflowReplay.Scenario.Happy,
    "dry enrichment projects writes without changing source, acquisition or approval owners" -> EnrichWorkflowReplay.Scenario.Dry,
    "stale enrichment preserves another writer's summary and finding without another model call" -> EnrichWorkflowReplay.Scenario.Stale,
    "upstream retraction outranks an enrichment status proposal" -> EnrichWorkflowReplay.Scenario.Retracted,
    "substantive enrichment status changes wait for a person" -> EnrichWorkflowReplay.Scenario.Proposal,
    "manual enrichment can apply a status proposal under the configured policy" -> EnrichWorkflowReplay.Scenario.Automatic,
    "automatic enrichment has no authority to apply a status proposal" -> EnrichWorkflowReplay.Scenario.AutomaticOrigin,
    "unresolved places retry and remain named without a fabricated point" -> EnrichWorkflowReplay.Scenario.UnknownPlace,
    "enrichment without stored text fails before models and upstream reads" -> EnrichWorkflowReplay.Scenario.NoText,
    "metadata and reference failures warn without discarding accepted enrichment" -> EnrichWorkflowReplay.Scenario.UpstreamDown,
    "the production ingest dispatcher preflights and queues one enrichment run" -> EnrichWorkflowReplay.Scenario.AutoIngest,
    "a master enrichment paused after metadata classifies and writes without loading again" -> EnrichWorkflowReplay.Scenario.MasterPaused,
    "an enrich manager's run, as library-housework under the shipped policy, makes every owner write" -> EnrichWorkflowReplay.Scenario.Managed
  ).foreach { (title, scenario) =>
    test(title)(withWorld(world => EnrichWorkflowReplay.verify(world, scenario)))
  }

  Vector(
    "acquisition ranks new stored candidates and queues DOI claims through their owners" -> AcquisitionWorkflowReplay.Scenario.Queued,
    "dry acquisition retains projections while candidate, job, source and queue owners remain unchanged" -> AcquisitionWorkflowReplay.Scenario.Dry,
    "an empty acquisition sweep closes without selecting or calling a model" -> AcquisitionWorkflowReplay.Scenario.Empty,
    "an acquisition claim joins an open item created during ranking" -> AcquisitionWorkflowReplay.Scenario.ClaimOpen,
    "an acquisition claim preserves a completed item and links it to the goal" -> AcquisitionWorkflowReplay.Scenario.ClaimDone,
    "legal acquisition counts successful ingests and queues misses and excess picks" -> AcquisitionWorkflowReplay.Scenario.Legal,
    "acquisition resumes committed ingest delivery without repeating a model or owner write" -> AcquisitionWorkflowReplay.Scenario.Resume,
    "a master acquisition run paused after discover ranks and queues without searching again" -> AcquisitionWorkflowReplay.Scenario.MasterPaused
  ).foreach { (title, scenario) =>
    test(title)(withWorld(world => AcquisitionWorkflowReplay.verify(world, scenario)))
  }

  private def plan: OpenWork.Plan = OpenWork.Plan(
    goal = Subject.lift.carried(goal),
    rationale = OpenWork.Text("Check the claim"),
    subGoals =
      Vector(OpenWork.SubGoal(Subject("zq-part"), OpenWork.Text("A bounded part"), None, Vector(OpenWork.Text("tag")))),
    queries = Vector(OpenWork.Text("synthetic claim"), OpenWork.Text("synthetic claim")),
    works = Vector(replyDoi, outsideDoi).map(doi =>
      OpenWork.Work(
        doi = Subject.lift.carried(doi),
        title = Some(OpenWork.Text("A later reply")),
        year = Some(OpenWork.Number(2020)),
        authors = Vector(OpenWork.Text("A. Example")),
        citekey = Some(Subject.lift.carried(old)),
        inCorpus = OpenWork.Flag(literal = true),
        isOa = OpenWork.Flag(literal = false),
        why = OpenWork.Text("Check this evidence")
      )
    ),
    dropped = Vector.empty
  )

  test("approved goal plans recheck current corpus holdings, claim acquisition items and preserve aliases"):
    withWorld { world =>
      seed(world)
      val _ = value(
        world.records.put(
          Goal.Slug("zq-part"),
          GoalRecordService.Put(
            Goal.Title("Keep this goal"),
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
      val _ = value(world.records.rename(Goal.Slug("zq-part"), to = Goal.Slug("zq-renamed")))
      val service = plans(world)
      val approved = RunApprovals.Decided(RunApprovals.Approved.yes, None, None)
      val run = Text.run(started(world, RunJobs.Dry.No)._2)
      val applied = value(service(run, plan, approved)(using Granted.ResearchWrite(Principal.Local), summon[Creator]))
      assertEquals(applied.created, GoalPlanService.Count(0))
      assertEquals(applied.linked, GoalPlanService.Count(1))
      assertEquals(applied.queued, GoalPlanService.Count(1))
      assertEquals(applied.skipped, Vector(Goal.Slug("zq-part")))
      val stored = value(world.goals.snapshot)
      val parent = stored.goals.find(_.goal.slug == goal).getOrElse(fail("parent"))
      assertEquals(parent.plan, Some(plan))
      assertEquals(parent.links.count(_.kind == Goal.Link.Kind.Query), 1)
      assert(parent.links.exists(link => link.kind == Goal.Link.Kind.Source && link.ref == Subject.lift.carried(reply)))
      assertEquals(value(world.worklist.list(Worklist.Scope.All)).size, 1)
      val _ = value(service(run, plan, approved)(using Granted.ResearchWrite(Principal.Local), summon[Creator]))
      assertEquals(value(world.worklist.list(Worklist.Scope.All)).size, 1)
      assertEquals(
        value(world.goals.snapshot).goals.find(_.goal.slug == Goal.Slug("zq-renamed")).map(_.goal.title),
        Some(Goal.Title("Keep this goal"))
      )
    }

  test("rejection and a failed goal-plan owner operation publish no partial goals, links or acquisition rows"):
    withWorld { world =>
      seed(world)
      val service = plans(world)
      val before = value(world.goals.snapshot)
      val run = Text.run(started(world, RunJobs.Dry.No)._2)
      val rejected = RunApprovals.Decided(RunApprovals.Approved.no, None, None)
      assertEquals(
        service(run, plan, rejected)(using Granted.ResearchWrite(Principal.Local), summon[Creator]),
        Right(GoalPlanService.Applied.empty)
      )
      assertEquals(value(world.goals.snapshot), before)
      val broken = plan
        .modify(_.works)
        .using(works => works :+ works.headOption.getOrElse(fail("work")).modify(_.doi).setTo(Subject("invalid")))
      val approved = RunApprovals.Decided(RunApprovals.Approved.yes, None, None)
      assert(service(run, broken, approved)(using Granted.ResearchWrite(Principal.Local), summon[Creator]).isLeft)
      assertEquals(value(world.goals.snapshot), before)
      assertEquals(value(world.worklist.list(Worklist.Scope.All)), Vector.empty)
      val rolled: Either[Problems, Unit] = world.transaction.atomically {
        service(run, plan, approved)(using Granted.ResearchWrite(Principal.Local), summon[Creator]).flatMap(_ =>
          Left(Worklist.missing(Worklist.Id(999)))
        )
      }
      assert(rolled.isLeft)
      assertEquals(value(world.goals.snapshot), before)
      assertEquals(value(world.worklist.list(Worklist.Scope.All)), Vector.empty)
    }

  test("approved sub-goals inherit their parent period and regions and a repeated plan leaves them intact"):
    withWorld { world =>
      seed(world)
      val _ = value(
        world.records.put(
          goal,
          GoalRecordService.Put(
            Goal.Title("Parent"),
            Goal.Status.Planned,
            None,
            Vector.empty,
            Vector(StoredGoal.Region("Synthetic region")),
            start = Some(Year(-500L)),
            end = Some(Year(-400L)),
            parent = None
          )
        )
      )
      val service = plans(world)
      val run = Text.run(started(world, RunJobs.Dry.No)._2)
      val approved = RunApprovals.Decided(RunApprovals.Approved.yes, None, None)
      val applied = value(service(run, plan, approved)(using Granted.ResearchWrite(Principal.Local), summon[Creator]))
      assertEquals(applied.created, GoalPlanService.Count(1))
      val state = value(world.goals.snapshot)
      val parent = state.goals.find(_.goal.slug == goal).getOrElse(fail("parent"))
      val child = state.goals.find(_.goal.slug == Goal.Slug("zq-part")).getOrElse(fail("child"))
      assertEquals(child.parentUid, Some(parent.mark.uid))
      assertEquals(child.period, parent.period)
      assertEquals(child.regions, parent.regions)
      val again = value(service(run, plan, approved)(using Granted.ResearchWrite(Principal.Local), summon[Creator]))
      assertEquals(again.created, GoalPlanService.Count(0))
      assertEquals(value(world.goals.snapshot).goals.find(_.goal.slug == Goal.Slug("zq-part")), Some(child))
    }

object CurrencyWorkflowContract:
  def planningUpstream: Scholarly = Scripted(retracted = false)
  private object Text extends Newtype[String, Pure]:
    def run(record: RunService.Record): AgentRun.Id = AgentRun.Id.lift.carried(carry(record.row.id.shown))
  def old: Citekey = Citekey("zqold2000_claim")
  def reply: Citekey = Citekey("zqnew2020_reply")
  def oldDoi: Work.Doi = Work.Doi("10.5555/zq.claim")
  def replyDoi: Work.Doi = Work.Doi("10.5555/zq.reply")
  def outsideDoi: Work.Doi = Work.Doi("10.5555/zq.outside")
  def goal: Goal.Slug = Goal.Slug("zq-goal")

  final case class Recorded(checkpoint: Checkpoint, kind: StepAttempt.Kind, model: Option[ModelRef.Wire])

  def pausedByMaster(
      world: World,
      lease: Lease,
      run: RunService.Record,
      recorded: Vector[Recorded]
  )(using Creator): Either[Problems, Unit] =
    for
      _ <- world.storage.runs.transition(lease, run.row.id, expected = RunState.Queued, to = RunState.Running)
      _ <- recorded.foldLeft[Either[Problems, Unit]](Right(()))((before, row) =>
        before.flatMap(_ =>
          world.storage.journal
            .record(
              lease,
              StepAttempt(
                run = run.row.id,
                checkpoint = row.checkpoint,
                attempt = StepState.Attempt(1),
                kind = row.kind,
                model = row.model,
                actualModel = row.model,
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
            .map(_ => ())
        )
      )
      _ <- world.storage.runs.transition(lease, run.row.id, expected = RunState.Running, to = RunState.Paused)
    yield ()

  final case class World(
      storage: RunStorage,
      sources: SourceService,
      findings: FindingService,
      citations: CitationService,
      search: SearchService,
      places: PlaceService,
      gazetteer: GazetteerService,
      assessments: AssessmentService,
      candidates: CandidateService,
      jobs: JobService,
      goals: GoalService,
      records: GoalRecordService,
      queues: QueueService,
      worklist: WorklistService,
      approvals: ApprovalService,
      transaction: SharedTransactor & Savepoints,
      clock: LeaseServiceContract.Moving,
      placements: FindingPlacements,
      master: MasterWaitingRuns
  )

  def citationSite(sources: SourceService): CitationService.Site =
    CitationService.Site(sources, Articles.none, depth = Cited.Graph.Depth(4), deepest = Cited.Graph.Depth(8))

  def gazetteerSite: GazetteerService.Site = GazetteerService.Site(
    Geocode.PlaceholderMin(4),
    openStartWindowYears = Gazetteer.WindowYears(300),
    pointAreaKinds = Gazetteer.DefaultPointAreaKinds.toSet,
    batch = GazetteerService.BatchSize(1000)
  )

  private def contributed(world: World, upstream: Scholarly): CurrencyCheck =
    val discovery = Discovery(
      world.sources,
      upstream,
      world.assessments,
      Discovery.Settings(
        Year(1900L),
        Scholarly.Limit(25),
        Scholarly.Limit(20),
        Scholarly.Limit(100),
        Assessment.Settings(Work.Count(50), Work.Count(3), Year(2018L))
      )
    )
    val proposals = StoredProposals()
    val settlement = new ApprovalService.Effects:
      def validate(record: ApprovalService.Record): Either[Problems, Unit] = proposals.read(record).map(_ => ())
      def apply(
          record: ApprovalService.Record
      )(using Granted[Permission.ResearchWrite], Creator): Either[Problems, ApprovalService.Result] =
        throw AssertionError("manual currency proposals must wait for a person")
      def failed(problems: Problems): ApprovalService.Result = ApprovalService.Result("failed")
    val articles = new Sweeping.Articles:
      def cited(article: Subject): Either[Problems, Vector[Citekey]] = Right(Vector.empty)
    val authorizer = ShippedPolicy.authorizer
    val services = CurrencyServices(
      world.goals,
      world.records,
      world.sources,
      Assessment.Publication(world.sources, world.assessments),
      articles,
      world.worklist,
      world.queues,
      world.approvals,
      proposals,
      settlement,
      Live.fixed(DecisionPolicy(Set.empty, Set.empty, Set.empty, None)),
      authorizer,
      ServerAnswers(),
      Live.fixed(CurrencyCheck.Settings(CurrencyCheck.Limit(30), Scholarly.Limit(20))),
      world.clock
    )
    CurrencyCheck(
      CurrencyCheck.Owner(
        sources = services,
        proposals = services,
        acquisition = services,
        log = services,
        messages = services,
        savepoints = world.transaction
      ),
      CurrencyUpstream(
        discovery,
        authorizer,
        Live.fixed(CurrencyCheck.Settings(CurrencyCheck.Limit(30), Scholarly.Limit(20)))
      ),
      WorkflowStorage.currency
    )

  private def noModels: RunProgram.Models = new RunProgram.Models:
    def diagnosedFor[Ts <: Tuple, A, B](
        definition: AgentDefinition[Ts],
        role: domain.automation.agents.AgentRole,
        name: Checkpoint.Name,
        ref: ModelRef,
        question: ToolLoop.Step[A],
        raw: RunSteps.Codec[A],
        codec: RunSteps.Codec[B],
        retries: StepState.MaxRetries,
        limit: Duration,
        allowed: Vector[ToolName]
    )(validate: (A, RunSteps.Round) -> Either[RunSteps.Rejection, B]): Either[RunSteps.Halt, B] =
      throw AssertionError("currency-check cannot call a model")

    def checked[Ts <: Tuple, A, B](
        definition: AgentDefinition[Ts],
        name: Checkpoint.Name,
        ref: ModelRef,
        question: ToolLoop.Step[A],
        raw: RunSteps.Codec[A],
        codec: RunSteps.Codec[B],
        retries: StepState.MaxRetries,
        limit: Duration,
        allowed: Vector[ToolName]
    )(validate: (A, RunSteps.Round) -> Either[RunSteps.Feedback, B]): Either[RunSteps.Halt, B] =
      throw AssertionError("currency-check cannot call a model")
    def branch[Ts <: Tuple, A, B](
        definition: AgentDefinition[Ts],
        name: Checkpoint.Name,
        ref: ModelRef,
        question: ToolLoop.Step[A],
        raw: RunSteps.Codec[A],
        codec: RunSteps.Codec[B],
        retries: StepState.MaxRetries,
        limit: Duration,
        allowed: Vector[ToolName]
    )(validate: (A, RunSteps.Round) -> Either[RunSteps.Feedback, B]): RunSteps.Branch[B]^ =
      throw AssertionError("currency-check cannot call a model")

  final private class Scripted(retracted: Boolean = true) extends Scholarly:
    val calls: SharedState[Vector[String]] = SharedState(Vector.empty)
    private def called(name: String): Unit =
      val _ = calls.updateAndGet(_ :+ name)
    def work(doi: Work.Doi): Either[Problems, Work] =
      called("work")
      val work = Work.empty(doi).modify(_.year).setTo(Some(Year(2000L)))
      Right(if retracted then work.modify(_.standing).setTo(Work.Standing.Retracted) else work)
    def updates(doi: Work.Doi): Either[Problems, Vector[Assessment.Update]] =
      called("updates")
      Right(Vector.empty)
    def citing(work: Work, since: Option[Year], limit: Scholarly.Limit): Either[Problems, Followup.Listed] =
      called("citing")
      val rows = Vector(replyDoi, outsideDoi, outsideDoi).map(doi =>
        Followup(
          Some(Work.Title("A later reply")),
          Some(Year(2020L)),
          Some(doi),
          None,
          None,
          Followup.Influence.Influential,
          Vector(Followup.Intent("result")),
          Vector(Followup.Context("The earlier claim is untenable."))
        )
      )
      Right(Followup.Listed(Followup.Backend.SemanticScholar, rows))
    def search(asked: Scholarly.Search): Either[Problems, Vector[Work]] = throw AssertionError("unexpected search")
    def references(doi: Work.Doi): Either[Problems, Deposited.Listed] = throw AssertionError("unexpected references")
    def article(page: Wikirefs.Page): Either[Problems, Wikirefs.Article] = throw AssertionError("unexpected article")
    def retractions(): Either[Problems, Retraction.Csv] = throw AssertionError("unexpected mirror refresh")

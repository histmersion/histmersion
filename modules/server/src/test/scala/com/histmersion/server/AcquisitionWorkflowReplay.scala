package com.histmersion
package server

import domain.automation.agents.{
  AgentDefinition,
  AgentRole,
  Checkpoint,
  Engine,
  Lease,
  RunService,
  RunState,
  StepAttempt,
  StepState
}
import domain.automation.agents.generation.CanonicalFiles
import domain.automation.goals.{GoalRecordService, GoalService}
import domain.automation.models.{Message, ModelClient, ModelClients, ModelRef, ModelStep, ModelTurn, ToolLoop}
import domain.automation.subjects.{AgentRun, Approval, Autopilot, Goal, Item, Subject, SubjectService}
import domain.automation.worklists.QueueItem
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.paging.Paging
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.acquisition.{
  Assessment,
  Attempt,
  Candidate,
  CandidateService,
  Deposited,
  Discovery,
  Fetching,
  Followup,
  Retraction,
  Scholarly,
  Searching,
  Sweeping,
  Wikirefs,
  Work,
  Worklist
}
import domain.library.ingest.{Converter, Ingest, Originals, StoredOriginals, Upload, Worker}
import domain.library.sources.Body
import domain.library.stored.StoredIngest
import domain.library.workflows.AcquisitionSweep
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import util.jobs.{Job, RunJobs}
import util.jobs.verified.Stage
import util.nonempty.NonEmptyVector
import util.runtime.Live
import util.storage.{Content, Files, Key, Location}

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.Assertions

import java.time.Duration
import java.util.concurrent.atomic.AtomicReference

import scala.collection.immutable.ArraySeq

object AcquisitionWorkflowReplay extends Assertions:
  enum Scenario derives CanEqual:
    case Queued, Dry, Empty, ClaimOpen, ClaimDone, Legal, Resume, MasterPaused

  private def goal: Goal.Slug = Goal.Slug("zq-acquisition")
  private def query: Subject = Subject("synthetic maritime evidence")
  private def first: Work.Doi = Work.Doi("10.5555/zq.first")
  private def second: Work.Doi = Work.Doi("10.5555/zq.second")
  private def third: Work.Doi = Work.Doi("10.5555/zq.third")
  private def fourth: Work.Doi = Work.Doi("10.5555/zq.fourth")
  private def closed: Work.Doi = Work.Doi("10.5555/zq.closed")
  private def ignored: Work.Doi = Work.Doi("10.5555/zq.ignored")
  private given Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Rest))
  private inline given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
  private def value[A](answer: Either[Problems, A]): A = answer.fold(problems => fail(problems.toString), identity)

  def verify(world: CurrencyWorkflowContract.World, scenario: Scenario): Unit =
    value(Files.temporary(Location.IngestOriginals) {
      execute(world, scenario, summon[Files])
    })

  private def execute(
      world: CurrencyWorkflowContract.World,
      scenario: Scenario,
      originalsFiles: Files^
  ): Unit =
    val _ = value(
      world.records.put(
        goal,
        GoalRecordService.Put(
          Goal.Title("Synthetic acquisition"),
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
    val _ = value(world.records.link(goal, Goal.Link.Kind.Query, query, None))
    val claims = Set(Scenario.ClaimOpen, Scenario.ClaimDone).contains(scenario)
    val works = if scenario == Scenario.Empty then Vector.empty
    else if claims then Vector(work(first))
    else Vector(first, second, third, fourth, closed, ignored).map(work)
    val picked = works.map(_.doi).flatten.filterNot(_ == ignored)
    val authorizer = Authorizer(new Authorizer.Policy:
      def permits(principal: Principal): Set[Grant.Name] =
        if principal == Principal.Local then Grant.all.map(_.name).toSet else Set.empty)
    val composition = TestComposition(LibraryOracleServer.bundled, Vector.empty, TestComposition.owner).serving(
      world.sources,
      world.findings,
      world.citations,
      storedMediaTransactions = Some(world.transaction),
      search = world.search,
      queues = world.queues,
      goals = world.goals,
      goalRecords = world.records
    )
    val model = Ranker(world, picked, scenario)
    val models = WorkflowModelReplay(world, model)
    val searchable = if scenario == Scenario.MasterPaused then Vector.empty else works
    val scholarly = ScholarlyWorks(searchable)
    val discovery = Discovery(
      world.sources,
      scholarly,
      world.assessments,
      Discovery.Settings(
        Year(1900L),
        searchLimit = Scholarly.Limit(25),
        followupsLimit = Scholarly.Limit(20),
        largest = Scholarly.Limit(100),
        Assessment.Settings(Work.Count(50), Work.Count(3), Year(2018L))
      )
    )
    val watch = Candidate.WatchKey(
      Worklist.Goal.lift.carried(goal),
      Candidate.WatchKind.Query,
      Candidate.Subject.lift.carried(query),
      Candidate.Index("openalex")
    )
    val sweeping = Sweeping(
      world.candidates,
      world.sources,
      GoalReads(world.goals),
      Sweeping.Known(Map.empty),
      world.worklist,
      Searching.Known(Map(watch -> searchable), Map.empty),
      Live.fixed(
        Sweeping.Settings(
          Vector(Candidate.Index("openalex")),
          Sweeping.Lookback(365),
          Searching.Limit(30),
          sources = Sweeping.Most(12),
          authors = Sweeping.Most(2),
          storedAuthors = Sweeping.Most(8),
          abstractChars = Candidate.Abstract.Chars(2000)
        )
      ),
      world.clock
    )
    val stored =
      if Set(Scenario.Dry, Scenario.MasterPaused).contains(scenario) then
        works.map(row => value(world.candidates.upsert(candidate(row, world))))
      else Vector.empty
    val spool = Files.inMemory(Location.Spool)
    def originals: StoredOriginals = StoredOriginals(
      originals = value(Files.existing(Location.IngestOriginals, originalsFiles.path(Key.Root))),
      acquired = spool
    )
    val fetcher = Copies()
    val settings = Live.fixed(
      AcquisitionSweep.Settings(
        AcquisitionSweep.Bounds(
          candidates = AcquisitionSweep.Limit(30),
          authors = AcquisitionSweep.Limit(4),
          abstractChars = AcquisitionSweep.Limit(600)
        ),
        Scholarly.Limit(15),
        ModelStep.Limits(
          ToolLoop.Iteration(4),
          ToolLoop.MaxTokens(1024),
          ModelStep.Retries(1),
          ModelStep.Chars(60000),
          retry = ModelStep.Retry(ModelStep.Chars(60000), ModelStep.Points(20))
        ),
        Duration.ofSeconds(30)
      )
    )
    def worker: Worker = Worker(
      Ingest.Queue(
        world.sources,
        originals,
        world.jobs,
        new Ingest.Queue.Items:
          def check(item: Ingest.Item): Either[Problems, Unit] =
            throw AssertionError("no acquisition item is passed to workflow ingest")
        ,
        Upload.Size(100000L),
        StoredIngest
      ),
      world.sources,
      originals,
      world.jobs,
      new Converter:
        def convert(original: Originals.Download, quality: Converter.Quality): Either[Problems, Converter.Document] =
          Right(
            Converter.Document(Body.Text("Converted acquisition evidence."), Converter.Pages(1), Converter.Images(0))
          )
    )
    val firstWorker = worker
    val initialQueue: Ingest.Queue = if scenario == Scenario.Resume then Delayed(firstWorker) else firstWorker
    def program(queue: Ingest.Queue): AcquisitionSweep = AcquisitionWiring(
      world.goals,
      world.records,
      world.sources,
      world.candidates,
      sweeping,
      discovery,
      fetcher,
      queue,
      world.worklist,
      world.queues,
      world.transaction,
      authorizer,
      ServerAnswers(),
      settings,
      models.selection,
      value(CanonicalFiles.bundledSource(AgentDefinition.bundled.flatMap(_.tools).distinct, AgentRole.values.toVector)),
      ManagerIngests(None),
      None,
      world.clock
    ).program
    val initial = models.engine(program(initialQueue), composition, authorizer)
    val lease = value(world.storage.leases.takeOver(Lease.Name.agents, Lease.Owner("acquire:1"), Lease.Ttl(300L)))
    val auto = Set(Scenario.Dry, Scenario.Legal, Scenario.Resume).contains(scenario)
    val asked = value(
      initial.start(
        lease,
        RunService.Request(
          RunJobs.Pipeline("acquisition-sweep"),
          RunJobs.Target.lift.carried(goal),
          if auto then RunJobs.Document("""{"autoIngest":2}""") else RunJobs.Document("{}"),
          if scenario == Scenario.Dry then RunJobs.Dry.Yes else RunJobs.Dry.No,
          starter = Some(Principal.Local),
          specification = RunJobs.Specification.empty
            .modify(_.budgetUsd)
            .setTo(Some(Decimal.budget))
            .modify(_.budgetTokens)
            .setTo(Some(RunJobs.BudgetTokens(400000L)))
        )
      )
    )
    assertEquals(asked.row.specification.targetKind, Some(RunJobs.TargetKind("goal")))
    assertEquals(asked.row.specification.goal, Some(RunJobs.Goal.lift.carried(goal)))
    assertEquals(asked.row.specification.citekey, None)
    if scenario == Scenario.MasterPaused then
      masterDiscovery(world, lease, asked, stored)
      val _ = value(initial.control(lease, asked.row.id, Engine.Action.Resume, Engine.Budget.unchanged))
    val outcome = value(initial.execute(lease, asked.row.id))
    if scenario == Scenario.MasterPaused then
      assertEquals(
        value(world.storage.journal.attempts(asked.row.id)).count(_.checkpoint.name.shown == "discover"),
        1
      )
    val activeWorker = if scenario == Scenario.Resume then worker else firstWorker
    val finished = if scenario == Scenario.Resume then
      assertEquals(outcome.state, RunState.Paused)
      assertEquals(value(world.sources.citekeys).size, 1)
      assertEquals(value(world.jobs.pending(Job.Kind("ingest"))).size, 1)
      assertEquals(value(world.queues.listed(QueueItem.List.Log)), Vector.empty)
      assert(outcome.row.observed.continuation.nonEmpty)
      val used = model.lookups.get()
      val replacement = value(
        world.storage.leases.takeOver(Lease.Name.agents, Lease.Owner("acquire:2"), Lease.Ttl(300L))
      )
      val resumed = models.engine(program(activeWorker), composition, authorizer)
      val _ = value(resumed.control(replacement, asked.row.id, Engine.Action.Resume, Engine.Budget.unchanged))
      val done = value(resumed.execute(replacement, asked.row.id))
      assertEquals(model.lookups.get(), used)
      done
    else outcome
    assertEquals(finished.state, RunState.Done)
    assertEquals(finished.row.observed.continuation, None)
    val attempts = value(world.storage.journal.attempts(asked.row.id))
    val ranks = attempts.filter(_.checkpoint.name.shown == "rank")
    assertEquals(model.requests.get().size, if scenario == Scenario.Empty then 0 else 2)
    if scenario != Scenario.Empty then
      assertEquals(ranks.map(_.checkpoint.state), Vector(StepState.Failed, StepState.Done))
      assert(model.requests.get().forall(_.tools.isEmpty))
      assert(model.requests.get().last.messages.exists {
        case Message.User(text)                                    => text.shown.contains("not a listed candidate")
        case Message.Assistant(_, _) | Message.ToolResult(_, _, _) => false
      })
    val acquisitions = value(world.worklist.list(Worklist.Scope.All))
    val links = value(world.goals.snapshot).goals.find(_.goal.slug == goal).getOrElse(fail("goal")).links
    if scenario == Scenario.Dry then
      assertEquals(acquisitions, Vector.empty)
      assertEquals(value(world.sources.citekeys), Vector.empty)
      assertEquals(value(world.queues.listed(QueueItem.List.Log)), Vector.empty)
      assertEquals(fetcher.calls.get(), Vector.empty)
      assertEquals(originalsFiles.list(Key.Root), Right(Vector.empty))
      assertEquals(value(world.jobs.counts), Job.Counts.none)
      assertEquals(
        value(
          world.candidates.list(
            CandidateService.Asked(
              Some(Worklist.Goal.lift.carried(goal)),
              Candidate.State.New,
              Paging.Size(30),
              Candidate.Offset.start
            )
          )
        ).candidates.size,
        works.size
      )
      val ingest = attempts.find(_.checkpoint.name.shown == "ingest").getOrElse(fail("ingest"))
      assert(ingest.wouldWrite.nonEmpty)
      assert(ingest.checkpoint.output.shown.contains("(dry run: not written)"))
      assertEquals(links.map(_.kind), Vector(Goal.Link.Kind.Query))
    else
      val logs = value(world.queues.listed(QueueItem.List.Log))
      assertEquals(logs.size, 1)
      assertEquals(logs.head.goal, Some(goal))
      assertEquals(logs.head.createdJob, Some(QueueItem.Job.lift.carried(Text.run(asked))))
      assertEquals(logs.head.mark.creator, if scenario == Scenario.Empty then AcquisitionSweep.creator else attribution)
      if auto then
        assertEquals(fetcher.calls.get(), Vector(first, second, third))
        assertEquals(
          value(world.sources.citekeys).toSet,
          Vector(second, third).flatMap(doi => work(doi).proposed).toSet
        )
        assertEquals(acquisitions.size, 3)
        assertEquals(links.count(_.kind == Goal.Link.Kind.Source), 2)
        val queuedJobs = value(world.jobs.pending(Job.Kind("ingest")))
        assertEquals(queuedJobs.size, 2)
        queuedJobs.foreach { child =>
          assertEquals(child.creator, attribution)
          val context = activeWorker.context(child).getOrElse(fail("ingest context"))
          assert(originals.read(context.sha256).exists(_.nonEmpty))
          val converted = value(activeWorker.process(child.id))
          assert(Stage.same(one = converted.stage, other = Stage.Done))
          assertEquals(value(world.sources.scan(context.citekey)), Some(Body.Text("Converted acquisition evidence.")))
          val source = value(world.sources.get(context.citekey))
          assertEquals(source.creator, attribution)
          assertEquals(source.sha256, Some(context.sha256))
        }
        assertEquals(originalsFiles.list(Key.Root).map(_.size), Right(2))
      else if claims then
        assertEquals(acquisitions.size, 1)
        val held = acquisitions.head
        assertEquals(held.creator, summon[Creator])
        assertEquals(held.reason, Some(Worklist.Reason("retained reason")))
        assertEquals(held.status, if scenario == Scenario.ClaimDone then Worklist.Status.Done else Worklist.Status.Open)
        assert(links.exists(link => link.kind == Goal.Link.Kind.QueueItem && link.ref.shown == held.id.shown))
      else assertEquals(acquisitions.size, if scenario == Scenario.Empty then 0 else 5)
      assert(acquisitions.filter(_.creator == attribution).forall(_.goal.contains(Worklist.Goal.lift.carried(goal))))
      val offered = value(
        world.candidates.list(
          CandidateService.Asked(
            Some(Worklist.Goal.lift.carried(goal)),
            Candidate.State.New,
            Paging.Size(30),
            Candidate.Offset.start
          )
        )
      )
      assertEquals(offered.candidates, Vector.empty)
      if scenario != Scenario.Empty then
        assertEquals(
          offered.counts.find(_.state == Candidate.State.Queued).map(_.count),
          Some(if claims then Candidate.Count(1) else Candidate.Count(5))
        )
        if !claims then
          assertEquals(offered.counts.find(_.state == Candidate.State.Seen).map(_.count), Some(Candidate.Count(1)))

  private def masterDiscovery(
      world: CurrencyWorkflowContract.World,
      lease: Lease,
      run: RunService.Record,
      stored: Vector[Candidate]
  ): Unit =
    val offered = stored.map(row =>
      s"""{"doi":"${row.doi.shown}","title":"${row.title.shown}","year":2000,"authors":["Synthetic Author"],"venue":null,"isOa":${row.isOa == Candidate.OpenAccess.Open},"query":"${query.shown}","abstractText":null}"""
    )
    val ids = stored.map(row => s""""${row.doi.shown}":${row.id.shown}""")
    val output = Text.output(
      s"""{"title":"Synthetic acquisition","notes":null,"queries":["${query.shown}"],"candidates":[${offered
          .mkString(",")}],"skipped":{},"stored":{${ids.mkString(",")}}}"""
    )
    value(
      CurrencyWorkflowContract.pausedByMaster(
        world,
        lease,
        run,
        Vector(
          CurrencyWorkflowContract.Recorded(
            Checkpoint(Checkpoint.Seq.first, Checkpoint.Name("discover"), StepState.Done, output),
            StepAttempt.Kind.Code,
            None
          )
        )
      )
    )

  private def attribution: Creator = Creator.Automated(
    Creator.Part.Known(Creator.Plugin("library")),
    Creator.Part.Known(Creator.Workflow("acquisition-sweep")),
    Creator.Part.Known(
      Creator.Agent.Model(
        definition = Creator.Definition("acquisition-ranker"),
        provider = Creator.Provider("local"),
        model = Creator.LanguageModel("scripted")
      )
    ),
    Creator.Part.Known(Creator.Surface.Internal)
  )

  private def work(doi: Work.Doi): Work =
    val title = if doi == first then Work.Title("First synthetic evidence")
    else if doi == second then Work.Title("Second synthetic evidence")
    else if doi == third then Work.Title("Third synthetic evidence")
    else if doi == fourth then Work.Title("Fourth synthetic evidence")
    else if doi == closed then Work.Title("Closed synthetic evidence")
    else Work.Title("Ignored synthetic evidence")
    Work
      .empty(doi)
      .modify(_.title)
      .setTo(Some(title))
      .modify(_.authors)
      .setTo(Vector(Work.Author("Synthetic Author")))
      .modify(_.year)
      .setTo(Some(Year(2000L)))
      .modify(_.access)
      .setTo(if doi == closed then Work.Access.Closed else Work.Access.Open)
      .modify(_.citedBy)
      .setTo(Some(Work.Count(100)))

  private def candidate(work: Work, world: CurrencyWorkflowContract.World): Candidate = Candidate(
    Candidate.Id(0L),
    Worklist.Goal.lift.carried(goal),
    Candidate.Doi.lift.carried(work.doi.getOrElse(fail("DOI"))),
    Candidate.Title.lift.carried(work.title.getOrElse(fail("title"))),
    work.year,
    work.authors.map(Candidate.Author.lift.carried(_)),
    None,
    None,
    if work.access == Work.Access.Open then Candidate.OpenAccess.Open else Candidate.OpenAccess.Closed,
    None,
    Vector(Candidate.FoundBy("initial query")),
    Candidate.State.New,
    firstSeen = Worklist.Time.of(world.clock),
    lastSeen = Worklist.Time.of(world.clock),
    summon[Creator]
  )

  final private class Ranker(world: CurrencyWorkflowContract.World, picks: Vector[Work.Doi], scenario: Scenario)
      extends ModelClients:
    private[AcquisitionWorkflowReplay] val requests = AtomicReference(Vector.empty[ModelTurn.Request])
    private[AcquisitionWorkflowReplay] val lookups = AtomicReference(0)
    def client(model: ModelRef): Either[Problems, ModelClient] =
      val _ = lookups.updateAndGet(_ + 1)
      Right(new ModelClient:
        def ref: ModelRef = model
        def features: Set[ModelClient.Feature] = Set(ModelClient.Feature.Tools)
        def turn(request: ModelTurn.Request): Either[Problems, ModelTurn] =
          val calls = requests.updateAndGet(_ :+ request)
          if calls.size == 1 && Set(Scenario.ClaimOpen, Scenario.ClaimDone).contains(scenario) then
            val _ = value(
              world.worklist.add(
                Worklist.Added(
                  Worklist.Text("Original https://doi.org/10.5555/zq.first"),
                  None,
                  if scenario == Scenario.ClaimDone then Worklist.Status.Done else Worklist.Status.Open,
                  Some(Worklist.Reason("retained reason")),
                  None,
                  None,
                  None,
                  summon[Creator]
                )
              )
            )
          val offered = if calls.size == 1 then Vector(Work.Doi("10.5555/zq.unknown")) else picks
          Right(
            ModelTurn(
              Some(Text.rank(offered)),
              Vector.empty,
              ModelTurn.Stop.EndTurn,
              None,
              ModelTurn.ServedBy("scripted")
            )
          ))
    def providers: Either[Problems, Vector[ModelClients.Provider]] = Right(Vector.empty)
    def models(provider: ModelRef.Provider): Either[Problems, Vector[ModelRef]] = Right(Vector.empty)
    def doctor(model: ModelRef, reach: ModelClients.Reach): Either[Problems, ModelClients.Doctor] = Right(
      ModelClients.Doctor(model, Vector.empty, Vector.empty)
    )

  final private class Copies extends Fetching:
    private[AcquisitionWorkflowReplay] val calls = AtomicReference(Vector.empty[Work.Doi])
    def generation: Attempt.Generation = Attempt.Generation("fixture-legal")
    def fetch(wanted: Fetching.Wanted, path: Fetching.Path): Fetching.Fetched =
      assertEquals(path, Fetching.Path.LegalOnly)
      val doi = wanted.doi.getOrElse(fail("DOI"))
      val _ = calls.updateAndGet(_ :+ doi)
      if doi == first then Fetching.Fetched.Missing(Vector.empty)
      else
        Fetching.Fetched.Found(
          Fetching.Copy(
            Fetching.Source("fixture-legal"),
            None,
            Upload.Bytes.lift.carried(Bytes.of(doi.shown)),
            Upload.Extension("pdf"),
            None
          )
        )

  final private class ScholarlyWorks(works: Vector[Work]) extends Scholarly:
    def work(doi: Work.Doi): Either[Problems, Work] =
      works.find(_.doi.contains(doi)).toRight(NonEmptyVector.one(Worklist.Problem.Unavailable))
    def search(asked: Scholarly.Search): Either[Problems, Vector[Work]] = Right(works)
    def references(doi: Work.Doi): Either[Problems, Deposited.Listed] = Right(
      Deposited.Listed(Deposited.Backend.Crossref, Vector.empty)
    )
    def updates(doi: Work.Doi): Either[Problems, Vector[Assessment.Update]] = Right(Vector.empty)
    def citing(work: Work, since: Option[Year], limit: Scholarly.Limit): Either[Problems, Followup.Listed] =
      throw AssertionError("no citing lookup")
    def article(page: Wikirefs.Page): Either[Problems, Wikirefs.Article] = throw AssertionError("no wiki lookup")
    def retractions(): Either[Problems, Retraction.Csv] = throw AssertionError("no mirror refresh")

  final private class GoalReads(service: GoalService) extends SubjectService:
    def goal(slug: Goal.Slug): Either[Problems, Option[Goal]] =
      service.snapshot.map(state => GoalService.State.located(state, slug).map(_.goal))
    def links(slug: Goal.Slug): Either[Problems, Vector[Goal.Link]] = service.snapshot.map(state =>
      GoalService.State.located(state, slug).toVector.flatMap(_.links.map(link => Goal.Link(slug, link.kind, link.ref)))
    )
    def allowance(now: Autopilot.Time): Either[Problems, Autopilot.Facts] = throw AssertionError("no allowance lookup")
    def items(manager: Item.Manager, kind: Item.Kind, targets: Set[Subject]): Either[Problems, Map[Subject, Item]] =
      throw AssertionError("no manager lookup")
    def rounds(runs: Set[AgentRun.Id]): Either[Problems, Map[AgentRun.Id, AgentRun.Round]] = throw AssertionError(
      "no rounds lookup"
    )
    def starts(runs: Set[AgentRun.Id]): Either[Problems, Map[AgentRun.Id, AgentRun.Start]] = throw AssertionError(
      "no starts lookup"
    )
    def goals(kind: Goal.Link.Kind, refs: Set[Subject]): Either[Problems, Map[Subject, Vector[Goal]]] =
      throw AssertionError("no goals lookup")
    def waiting(kinds: Set[Approval.Kind], subjects: Set[Subject]): Either[Problems, Map[Subject, Vector[Approval]]] =
      throw AssertionError("no approvals lookup")

  final private class Delayed(delegate: Worker) extends Ingest.Queue:
    private val first = AtomicReference(true)
    def publisher: Ingest.Queue.Publication = delegate.publisher
    def prepare(asked: Ingest, upload: Upload, creator: Creator)(using
        Granted.LibraryWrite
    ): Either[Problems, Ingest.Queue.Prepared] = delegate.prepare(asked, upload, creator)
    def publish(prepared: Ingest.Queue.Prepared)(using Granted.LibraryWrite): Either[Problems, Job] =
      delegate.publish(prepared)
    def restore(job: Job): Either[Problems, Unit] = delegate.restore(job)
    def activate(job: Id[Job])(using Granted.LibraryWrite): Either[Problems, Unit] =
      if first.getAndSet(false) then Left(NonEmptyVector.one(Worker.Refused.Stopped)) else delegate.activate(job)
    def enqueue(asked: Ingest, upload: Upload, creator: Creator)(using Granted.LibraryWrite): Either[Problems, Job] =
      delegate.enqueue(asked, upload, creator)
    def reocr(citekey: Citekey, quality: Converter.Quality, creator: Creator)(using
        Granted.LibraryWrite
    ): Either[Problems, Job] = delegate.reocr(citekey, quality, creator)
    def context(job: Job): Option[Ingest.Context] = delegate.context(job)
    def pending(job: Id[Job]): Option[Ingest.Queue.Pending] = delegate.pending(job)
    def take(job: Id[Job]): Option[Ingest.Queue.Pending] = delegate.take(job)

  private object Bytes extends Newtype[ArraySeq[Byte], Pure]:
    def of(text: String): T = carry(ArraySeq.unsafeWrapArray(Array.from(Content.utf8(text).toBytes)))
  private object Text extends Newtype[String, Pure]:
    def output(document: String): Checkpoint.Output = Checkpoint.Output.lift.carried(carry(document))
    def rank(dois: Vector[Work.Doi]): Message.Text = Message.Text.lift.carried(carry(s"""{"picks":[${dois
        .map(doi => s"""{"doi":"${doi.shown}","why":"Supports the synthetic goal"}""")
        .mkString(",")}]}"""))
    def run(record: RunService.Record): T = carry(record.row.id.shown)
  private object Decimal extends Newtype[BigDecimal, Pure]:
    def budget: RunJobs.BudgetUsd = RunJobs.BudgetUsd.lift.carried(carry(BigDecimal(10)))

package com.histmersion
package domain.library.managers

import domain.automation.agents.{Lease, LeaseService, RunService}
import domain.automation.goals.{GoalRecordService, GoalService}
import domain.automation.managers.{Cron, Manager, ManagerService, ManagerState}
import domain.automation.subjects.{Goal, Subject}
import domain.automation.workflows.ManagerKindDefinition
import domain.automation.worklists.{QueueItem, QueueService}
import domain.kernel.creator.Creator
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.{Problem, Problems}
import domain.library.{Citekey, LibraryState}
import domain.library.acquisition.{
  Acquiring,
  Attempt,
  AttemptService,
  Candidate,
  CandidateService,
  Recheck,
  Work,
  Worklist,
  WorklistService
}
import domain.library.sources.{ArticleMentions, Body, Passages, SourceService}
import domain.library.workflows.AcquisitionSweep
import kernel.Newtype
import kernel.boundary.text.Show.shown
import util.data.exchange.Carried
import util.database.{SharedMemory, SharedState}
import util.identity.{IdentityExchange, Ids, Origin}
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.{Random, SplittableRandom}

import scala.caps.SharedCapability

final class WatchBacklogSuite extends FunSuite:
  import WatchBacklogSuite.*

  private given Creator = Creator.unrecorded
  private inline given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)

  private def ok[A](found: Either[Problems, A]): A = found.fold(problems => fail(problems.toString), identity)

  test("a watcher parks a legal pick once; parked again it is known, and only that watcher holds it"):
    val world = World(Map.empty, None, Map.empty)
    val first = world.watcher(Manager.Id("watch:zq-walls"), walls)
    val other = world.watcher(Manager.Id("watch:zq-tin"), tin)
    assertEquals(ok(world.backlog.parked(first, work(Work.Doi("10.5555/zq.a"), walls), None)), Waiting)
    assertEquals(ok(world.backlog.parked(first, work(Work.Doi("10.5555/zq.a"), walls), None)), Known)
    assertEquals(ok(world.backlog.held(first)), Set(Work.Doi("10.5555/zq.a")))
    assertEquals(ok(world.backlog.held(other)), Set.empty[Work.Doi])
    assertEquals(
      ok(world.backlog.waiting(first)),
      WatchKind.Waiting(own = IngestBacklog.Count(1), all = IngestBacklog.Count(1))
    )

  test("a drain ingests within each watcher's day and the shared allowance, in order, links goals, logs one line"):
    val world =
      World(Map(Manager.Id("watch:zq-walls") -> IngestBacklog.Count(4)), Some(IngestBacklog.Count(2)), Map.empty)
    val walled = world.watcher(Manager.Id("watch:zq-walls"), walls)
    val tinned = world.watcher(Manager.Id("watch:zq-tin"), tin)
    Vector("10.5555/zq.a1", "10.5555/zq.a2", "10.5555/zq.a3").foreach { doi =>
      val _ = ok(world.backlog.parked(walled, work(Dois.of(doi), walls), None))
    }
    Vector("10.5555/zq.b1", "10.5555/zq.b2").foreach { doi =>
      val _ = ok(world.backlog.parked(tinned, work(Dois.of(doi), tin), None))
    }
    val drained = ok(world.backlog.drain(Manager.Time.at(clock), world.legal))
    assertEquals(
      drained,
      Vector(
        IngestBacklog.Drained.Ingested(Citekey("zq_ingested")),
        IngestBacklog.Drained.Ingested(Citekey("zq_ingested"))
      )
    )
    assertEquals(world.asked.get(), Vector(Dois.of("10.5555/zq.a1"), Dois.of("10.5555/zq.b1")))
    assertEquals(
      ok(world.managers.items(walled, Set(Manager.Item.Status.Done))).map(_.target),
      Vector(Manager.Item.Target("10.5555/zq.a1"))
    )
    assertEquals(
      ok(world.managers.events(walled, None, Manager.Event.Limit(10)))
        .map(_.kind)
        .count(_ == Manager.Event.Kind.Ingested),
      1
    )
    val logged = ok(world.queues.listed(QueueItem.List.Log)).map(item => Texts.of(item.text))
    assertEquals(logged.size, 1)
    assert(logged.head.startsWith("ingest backlog: 2 ingested"), logged.head)
    assertEquals(
      ok(world.backlog.waiting(walled)),
      WatchKind.Waiting(own = IngestBacklog.Count(2), all = IngestBacklog.Count(3))
    )

  test("each watcher's backlog and the days it drains in at its own and the shared allowance, as master's read did"):
    val world = World(
      Map(Manager.Id("watch:zq-walls") -> IngestBacklog.Count(4)),
      Some(IngestBacklog.Count(2)),
      Map.empty,
      cap = WatchBacklogSuite.SharedCap(Some(IngestBacklog.Count(3)))
    )
    val walled = world.watcher(Manager.Id("watch:zq-walls"), walls)
    val tinned = world.watcher(Manager.Id("watch:zq-tin"), tin)
    val idle = world.watcher(Manager.Id("watch:zq-idle"), walls, Manager.Config.empty)
    Vector("10.5555/zq.a1", "10.5555/zq.a2", "10.5555/zq.a3").foreach { doi =>
      val _ = ok(world.backlog.parked(walled, work(Dois.of(doi), walls), None))
    }
    Vector("10.5555/zq.b1", "10.5555/zq.b2").foreach { doi =>
      val _ = ok(world.backlog.parked(tinned, work(Dois.of(doi), tin), None))
    }
    val _ = ok(world.backlog.parked(idle, work(Dois.of("10.5555/zq.c1"), walls), None))
    val listed = ok(world.managers.listed)
    assertEquals(
      ok(world.backlog.outlooks(listed, Manager.Time.at(clock))),
      Map(
        walled -> IngestBacklog.Outlook(IngestBacklog.Count(3), Some(IngestBacklog.Days.of(1))),
        tinned -> IngestBacklog.Outlook(IngestBacklog.Count(2), Some(IngestBacklog.Days.of(0))),
        idle -> IngestBacklog.Outlook(IngestBacklog.Count(1), None)
      )
    )
    assertEquals(ok(world.backlog.outlooks(Vector.empty, Manager.Time.at(clock))), Map.empty)

  test("no legal copy goes to the acquisition list with its attempt and stops; another failure holds it"):
    val world = World(
      Map.empty,
      None,
      Map(
        Dois.of("10.5555/zq.none") -> Right(
          WatchBacklog.Legal.Fetched.NoCopy(Work.empty(Dois.of("10.5555/zq.none")), Vector.empty)
        ),
        Dois.of("10.5555/zq.down") -> Left(NonEmptyVector.one(Worklist.Problem.Unavailable))
      )
    )
    val walled = world.watcher(Manager.Id("watch:zq-walls"), walls)
    val _ = ok(world.backlog.parked(walled, work(Dois.of("10.5555/zq.none"), walls), None))
    val _ = ok(world.backlog.parked(walled, work(Dois.of("10.5555/zq.down"), walls), None))
    val drained = ok(world.backlog.drain(Manager.Time.at(clock), world.legal))
    assertEquals(drained.size, 2)
    assert(drained.head match
      case IngestBacklog.Drained.Queued(_) => true
      case IngestBacklog.Drained.Ingested(_) | IngestBacklog.Drained.Known(_) | IngestBacklog.Drained.Retried |
          IngestBacklog.Drained.Lost =>
        false)
    assertEquals(drained.last, IngestBacklog.Drained.Retried)
    val listed = ok(world.worklist.list(Worklist.Scope.All))
    assertEquals(
      listed.flatMap(item => Work.Doi.within(Work.Written.lift.carried(item.text))),
      Vector(Dois.of("10.5555/zq.none"))
    )
    val tried = ok(world.attempts.of(listed.map(_.id))).getOrElse(listed.head.id, Vector.empty)
    assertEquals(
      tried.map(attempt => (attempt.trigger, attempt.outcome, attempt.generation)),
      Vector((Attempt.Trigger.WatcherBacklog, Attempt.Outcome.NoCopy, generation))
    )
    val stopped = ok(world.managers.items(walled, Set(Manager.Item.Status.Stopped)))
    assertEquals(stopped.map(_.target), Vector(Manager.Item.Target("10.5555/zq.none")))
    val held = ok(world.managers.items(walled, Set(Manager.Item.Status.Held)))
    assertEquals(
      held.map(item => (item.target, item.failures)),
      Vector(Manager.Item.Target("10.5555/zq.down") -> Manager.Item.Failures(1))
    )
    assert(held.head.hold.exists(_.until.nonEmpty))

  test("a failure past the last retry goes to the acquisition list with a failed attempt"):
    val world = World(
      Map.empty,
      None,
      Map(Dois.of("10.5555/zq.down") -> Left(NonEmptyVector.one(Worklist.Problem.Unavailable))),
      maxFailures = Manager.Config.Count(0)
    )
    val walled = world.watcher(Manager.Id("watch:zq-walls"), walls)
    val _ = ok(world.backlog.parked(walled, work(Dois.of("10.5555/zq.down"), walls), None))
    val drained = ok(world.backlog.drain(Manager.Time.at(clock), world.legal))
    val listed = ok(world.worklist.list(Worklist.Scope.All))
    assertEquals(drained, listed.map(item => IngestBacklog.Drained.Queued(item.id)))
    val tried = ok(world.attempts.of(listed.map(_.id))).getOrElse(listed.head.id, Vector.empty)
    assertEquals(tried.map(_.trigger), Vector(Attempt.Trigger.WatcherBacklog))
    assert(tried.head.outcome match
      case Attempt.Outcome.Failed(_) => true
      case Attempt.Outcome.Closed(_) | Attempt.Outcome.Fetched(_) | Attempt.Outcome.NoCopy |
          Attempt.Outcome.Legacy(_, _) | Attempt.Outcome.Unreadable(_, _, _) =>
        false)

  test("a work the library already holds is settled and linked to the goal, never fetched"):
    val world = World(Map.empty, None, Map.empty)
    val walled = world.watcher(Manager.Id("watch:zq-walls"), walls)
    world.holding(Citekey("zq_held"), Dois.of("10.5555/zq.held"))
    val _ = ok(world.backlog.parked(walled, work(Dois.of("10.5555/zq.held"), walls), None))
    assertEquals(
      ok(world.backlog.drain(Manager.Time.at(clock), world.legal)),
      Vector(IngestBacklog.Drained.Known(Citekey("zq_held")))
    )
    assertEquals(world.asked.get(), Vector.empty)
    assertEquals(
      ok(world.managers.items(walled, Set(Manager.Item.Status.Done))).map(_.target),
      Vector(Manager.Item.Target("10.5555/zq.held"))
    )
    assert(world.links(walls).contains(Goal.Link.Kind.Source -> Subject("zq_held")), world.links(walls).toString)
    assertEquals(ok(world.worklist.list(Worklist.Scope.All)), Vector.empty)

  test("a watcher not opted in to auto-ingest, or paused, keeps its backlog; the drain asks nothing"):
    val world = World(Map.empty, None, Map.empty)
    val manual = world.watcher(Manager.Id("watch:zq-walls"), walls, Manager.Config.empty)
    val paused = world.watcher(Manager.Id("watch:zq-tin"), tin)
    val _ = ok(
      world.managers.moved(
        paused,
        expected = Manager.State.Active,
        to = Manager.State.Paused,
        pauseRuns = Manager.PauseRuns(literal = false)
      )
    )
    val _ = ok(world.backlog.parked(manual, work(Dois.of("10.5555/zq.m"), walls), None))
    val _ = ok(world.backlog.parked(paused, work(Dois.of("10.5555/zq.p"), tin), None))
    assertEquals(ok(world.backlog.drain(Manager.Time.at(clock), world.legal)), Vector.empty)
    assertEquals(world.asked.get(), Vector.empty)
    assertEquals(ok(world.queues.listed(QueueItem.List.Log)), Vector.empty)

  test("repair-acquire previews, then moves a sweep's open-access item, removes a held one, keeps the rest"):
    val world = World(Map.empty, None, Map.empty)
    val walled = world.watcher(Manager.Id("watch:zq-walls"), walls)
    val run = world.sweep(walled, walls)
    val open = world.swept(run, walls, Dois.of("10.5555/zq.open"), Candidate.OpenAccess.Open)
    val held = world.swept(run, walls, Dois.of("10.5555/zq.held"), Candidate.OpenAccess.Open)
    val closed = world.swept(run, walls, Dois.of("10.5555/zq.closed"), Candidate.OpenAccess.Closed)
    val person = world.personal(Dois.of("10.5555/zq.person"))
    world.holding(Citekey("zq_held"), Dois.of("10.5555/zq.held"))

    val preview = ok(world.repair.repair(IngestBacklog.Repair.Mode.DryRun, IngestBacklog.Repair.By.person))
    assertEquals(
      preview.rows.map(row => row.item -> row.action),
      Vector(
        open -> IngestBacklog.Repair.Action.Move(None),
        held -> IngestBacklog.Repair.Action.Remove(Citekey("zq_held")),
        closed -> IngestBacklog.Repair.Action.Keep(IngestBacklog.Repair.Kept.NoLegalCopyKnown)
      )
    )
    assertEquals(preview.untouched, IngestBacklog.Count(1))
    assertEquals(ok(world.worklist.list(Worklist.Scope.Open)).map(_.id), Vector(open, held, closed, person))
    assertEquals(ok(world.backlog.held(walled)), Set.empty[Work.Doi])
    assertEquals(ok(world.queues.listed(QueueItem.List.Log)), Vector.empty)

    val applied = ok(world.repair.repair(IngestBacklog.Repair.Mode.Apply, IngestBacklog.Repair.By.person))
    assertEquals((applied.moved, applied.removed, applied.kept), (one, one, one))
    assertEquals(applied.backlog, one)
    assertEquals(ok(world.worklist.list(Worklist.Scope.Open)).map(_.id), Vector(closed, person))
    assertEquals(ok(world.backlog.held(walled)), Set(Dois.of("10.5555/zq.open")))
    assert(world.links(walls).contains(Goal.Link.Kind.Source -> Subject("zq_held")), world.links(walls).toString)
    assertEquals(
      world.links(walls).filter(_._1 == Goal.Link.Kind.QueueItem).map(_._2),
      Vector(Dois.subject(closed))
    )
    val logged = ok(world.queues.listed(QueueItem.List.Log)).map(item => Texts.of(item.text))
    assertEquals(logged.size, 1)
    assert(logged.head.startsWith("repair-acquire (person): 1 legal open-access work(s) moved"), logged.head)

    val again = ok(world.repair.repair(IngestBacklog.Repair.Mode.Apply, IngestBacklog.Repair.By.person))
    assertEquals(
      again.rows.map(row => row.item -> row.action),
      Vector(closed -> IngestBacklog.Repair.Action.Keep(IngestBacklog.Repair.Kept.NoLegalCopyKnown))
    )
    assertEquals(ok(world.queues.listed(QueueItem.List.Log)).size, 1)

  test("repair-acquire keeps a sweep item whose watcher does not ingest or settled the work before"):
    val world = World(Map.empty, None, Map.empty)
    val manual = world.watcher(Manager.Id("watch:zq-tin"), tin, Manager.Config.empty)
    val walled = world.watcher(Manager.Id("watch:zq-walls"), walls)
    val manualItem = world.swept(world.sweep(manual, tin), tin, Dois.of("10.5555/zq.m"), Candidate.OpenAccess.Open)
    val settledItem =
      world.swept(world.sweep(walled, walls), walls, Dois.of("10.5555/zq.s"), Candidate.OpenAccess.Open)
    val _ = ok(world.backlog.parked(walled, work(Dois.of("10.5555/zq.s"), walls), None))
    val entry = ok(world.managers.items(walled, Set.empty)).head
    val _ = ok(
      world.managers.transition(
        entry.id,
        Manager.Item.Status.Pending,
        Manager.Item.Change.of(entry).modify(_.status).setTo(Manager.Item.Status.Stopped),
        Manager.Item.Status.Move.Proceed
      )
    )
    val applied = ok(world.repair.repair(IngestBacklog.Repair.Mode.Apply, IngestBacklog.Repair.By.person))
    assertEquals(
      applied.rows.map(row => row.item -> row.action),
      Vector(
        manualItem -> IngestBacklog.Repair.Action.Keep(IngestBacklog.Repair.Kept.WatcherManual(manual)),
        settledItem -> IngestBacklog.Repair.Action.Keep(IngestBacklog.Repair.Kept.SettledBefore(entry.id))
      )
    )
    assertEquals(ok(world.worklist.list(Worklist.Scope.Open)).map(_.id), Vector(manualItem, settledItem))

object WatchBacklogSuite:
  final case class SharedCap(perDay: Option[IngestBacklog.Count])

  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-25T10:00:00Z"), ZoneOffset.UTC)
  private def walls: Goal.Slug = Goal.Slug("zq-walls")
  private def tin: Goal.Slug = Goal.Slug("zq-tin")
  private def one: IngestBacklog.Count = IngestBacklog.Count(1)
  private def generation: Attempt.Generation = Attempt.Generation("zq-legal-chain")
  private def Waiting: AcquisitionSweep.Backlog.Placement = AcquisitionSweep.Backlog.Placement.Waiting
  private def Known: AcquisitionSweep.Backlog.Placement = AcquisitionSweep.Backlog.Placement.Known
  private def origin: Id[Origin] =
    Id.v7[Origin](Instant.parse("2026-12-05T10:00:00Z"), Id.Random(high = 1L, low = 2L))
  private def optedIn: Manager.Config =
    Manager.Config.empty.modify(_.autoIngest).setTo(Some(Manager.Config.Flag(literal = true)))

  private def work(doi: Work.Doi, goal: Goal.Slug): IngestBacklog.Parked =
    IngestBacklog.Parked(
      doi,
      Work.Title("A synthetic work"),
      None,
      Vector.empty,
      None,
      Vector(goal),
      IngestBacklog.Why("fits"),
      None,
      None
    )

  object Dois extends Newtype[String, Pure]:
    def of(raw: String): Work.Doi = Work.Doi.lift.carried(carry(raw))
    def state(doi: Work.Doi): Manager.Item.State = Manager.Item.State.lift.carried(lift.carried(doi))
    def job(run: RunService.Record): Worklist.Job = Worklist.Job.lift.carried(carry(run.row.id.shown))
    def subject(item: Worklist.Id): Subject = Subject.lift.carried(carry(item.shown))
    def text(doi: Work.Doi, access: Candidate.OpenAccess): Worklist.Text =
      Worklist.Text.lift.carried(
        carry(
          s"A synthetic work. https://doi.org/${unwrap(lift.carried(doi))}" +
            (if access == Candidate.OpenAccess.Open then " (open access)" else "")
        )
      )

  object Texts extends Newtype[String, Pure]:
    def of(text: QueueItem.Text): String = unwrap(lift.carried(text))

  final class States extends IngestBacklog.States:
    private val held = SharedState(Map.empty[Manager.Item.State, IngestBacklog.Parked])
    def read(state: Manager.Item.State): Either[Problems, IngestBacklog.Parked] =
      held.get().get(state).toRight(NonEmptyVector.one(Worklist.Problem.IncompleteState))
    def written(state: Manager.Item.State, parked: IngestBacklog.Parked): Manager.Item.State =
      val written = Dois.state(parked.doi)
      val _ = held.updateAndGet(_.updated(written, parked))
      written

  final class World(
      spent: Map[Manager.Id, IngestBacklog.Count],
      shared: Option[IngestBacklog.Count],
      refused: Map[Work.Doi, Either[Problems, WatchBacklog.Legal.Fetched]],
      maxFailures: Manager.Config.Count = Manager.Config.Count(3),
      cap: WatchBacklogSuite.SharedCap = WatchBacklogSuite.SharedCap(None)
  )(using Creator)
      extends SharedCapability:
    private given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
    private val memory = SharedMemory()
    private val carried = Carried.Site(clock, Ids(clock, Random(11)), origin)
    private val goalState = memory.cell(GoalService.State.empty)
    private val identities = IdentityExchange.InMemory(memory.cell(IdentityExchange.State.empty))
    private val records = GoalRecordService.InMemory(goalState, identities, carried)
    private val leases = LeaseService.InMemory(memory.cell(Map.empty), clock)
    private val runs: RunService = RunService.InMemory(
      RunJobs.InMemory(memory.cell(Map.empty)),
      leases,
      clock,
      IdSource.counting(clock.instant()),
      new RunService.Documents:
        def canonical(document: RunJobs.Document): Either[Problems, RunJobs.Document] = Right(document)
    )
    val managers: ManagerService = ManagerService.InMemory(
      memory.cell(ManagerState.empty),
      ManagerService.Goals.over(GoalService.InMemory(goalState, identities, carried)),
      clock
    )
    val worklist: WorklistService = WorklistService.InMemory(memory.cell(WorklistService.State.empty), clock)
    val attempts: AttemptService = AttemptService.InMemory(memory.cell(Map.empty), worklist)
    private val candidates = CandidateService.InMemory(memory.cell(CandidateService.State.empty), clock)
    val queues: QueueService = QueueService.InMemory(memory.cell(Vector.empty), carried)
    val asked: SharedState[Vector[Work.Doi]] = SharedState(Vector.empty)
    private val sources = SourceService.InMemory(
      memory.cell(LibraryState.empty),
      SourceService.Site(
        clock = clock,
        passages = Passages.Limits(
          shown = Passages.Count(10),
          maxShown = Passages.Count(50),
          context = Body.Length(600),
          maxContext = Body.Length(3000),
          maxMatches = Passages.Count(10000),
          time = Passages.Millis(2000L)
        ),
        fullText = Body.Length(40),
        chunk = Body.Length(30),
        mentions = ArticleMentions.none,
        ids = Ids(clock, SplittableRandom(7L)),
        origin = origin
      )
    )
    val legal: WatchBacklog.Legal = new WatchBacklog.Legal:
      def generation: Attempt.Generation = WatchBacklogSuite.generation
      def ingest(doi: Work.Doi)(using Creator, Granted.LibraryWrite): Either[Problems, WatchBacklog.Legal.Fetched] =
        val _ = asked.updateAndGet(_ :+ doi)
        refused.getOrElse(doi, Right(WatchBacklog.Legal.Fetched.Ingested(Citekey("zq_ingested"))))
    private val ingests = new WatchKind.Ingests:
      def today(manager: Manager.Id, now: Manager.Time): Either[Problems, IngestBacklog.Count] =
        Right(spent.getOrElse(manager, IngestBacklog.Count.none))
      def sharedLeft(now: Manager.Time): Either[Problems, Option[IngestBacklog.Count]] = Right(shared)
      def sharedCap(now: Manager.Time): Either[Problems, Option[IngestBacklog.Count]] = Right(cap.perDay)
      def backlog(manager: Manager.Id): Either[Problems, Option[WatchKind.Waiting]] = Right(None)
    val backlog: WatchBacklog = WatchBacklog(
      managers,
      sources,
      worklist,
      attempts,
      records,
      queues,
      States(),
      ingests,
      Live.fixed(
        IngestBacklog.Settings(
          drainPerTick = IngestBacklog.Count(3),
          autoIngestPerDay = Manager.Config.Count(5),
          retries = Manager.Retries(Manager.Config.Minutes(5), Manager.Config.Minutes(60), maxFailures)
        )
      ),
      Live.fixed(Recheck.Settings(Recheck.Count(5), Recheck.Count(20), Attempt.Kept(5))),
      clock
    )
    val repair: BacklogRepair =
      BacklogRepair(backlog, managers, runs, worklist, candidates, sources, records, queues, clock)

    def watcher(id: Manager.Id, goal: Goal.Slug, config: Manager.Config = optedIn): Manager.Id =
      val _ = records.put(
        goal,
        GoalRecordService.Put(
          Goal.Title("A goal"),
          Goal.Status.Seeding,
          None,
          Vector.empty,
          Vector.empty,
          start = None,
          end = None,
          None
        )
      )
      managers
        .create(
          ManagerService.Created(
            id,
            ManagerKindDefinition.Kind("watch"),
            Some(goal),
            Manager.State.Active,
            Manager.PauseRuns(literal = false),
            config,
            Option.empty[Cron.Text],
            Option.empty[Cron.Time]
          )
        )
        .fold(problems => throw AssertionError(problems.toString), _.id)

    def holding(citekey: Citekey, doi: Work.Doi): Unit =
      val _ = sources
        .put(citekey, Acquiring.put(citekey, Some(doi), Some(Work.empty(doi)), None, Vector.empty), summon[Creator])
        .fold(problems => throw AssertionError(problems.toString), identity)

    def links(goal: Goal.Slug): Vector[(Goal.Link.Kind, Subject)] =
      goalState.get().goals.filter(_.goal.slug == goal).flatMap(_.links.map(link => link.kind -> link.ref))

    def sweep(watcher: Manager.Id, goal: Goal.Slug): RunService.Record =
      val lease = leases
        .takeOver(Lease.Name.agents, Lease.Owner("holder:1"), Lease.Ttl(300L))
        .fold(problems => throw Problem.Raised(problems), identity)
      runs
        .start(
          lease,
          RunService.Request(
            RunJobs.Pipeline("acquisition-sweep"),
            RunJobs.Target.lift.carried(goal),
            RunJobs.Document("{}"),
            RunJobs.Dry.No,
            specification =
              RunJobs.Specification.empty.modify(_.manager).setTo(Some(RunJobs.Manager.lift.carried(watcher)))
          )
        )
        .fold(problems => throw AssertionError(problems.toString), identity)

    def swept(run: RunService.Record, goal: Goal.Slug, doi: Work.Doi, access: Candidate.OpenAccess): Worklist.Id =
      val _ = candidates
        .upsert(
          Candidate(
            id = Candidate.Id(0L),
            goal = Worklist.Goal.lift.carried(goal),
            doi = Candidate.Doi.lift.carried(doi),
            title = Candidate.Title("A synthetic work"),
            year = None,
            authors = Vector.empty,
            venue = None,
            abstractText = None,
            isOa = access,
            arxivId = None,
            foundBy = Vector.empty,
            state = Candidate.State.Queued,
            firstSeen = Worklist.Time.of(clock),
            lastSeen = Worklist.Time.of(clock),
            creator = summon[Creator]
          )
        )
        .fold(problems => throw AssertionError(problems.toString), identity)
      val item = acquired(doi, Dois.text(doi, access), Some(goal), Some(Dois.job(run)))
      val _ = records
        .link(goal, Goal.Link.Kind.QueueItem, Dois.subject(item), None)
        .fold(problems => throw AssertionError(problems.toString), identity)
      item

    def personal(doi: Work.Doi): Worklist.Id = acquired(doi, Dois.text(doi, Candidate.OpenAccess.Open), None, None)

    private def acquired(
        doi: Work.Doi,
        text: Worklist.Text,
        goal: Option[Goal.Slug],
        job: Option[Worklist.Job]
    ): Worklist.Id =
      worklist
        .acquire(
          doi,
          Worklist.Added(
            text,
            None,
            Worklist.Status.Open,
            None,
            None,
            goal.map(Worklist.Goal.lift.carried(_)),
            job,
            summon[Creator]
          )
        )
        .fold(problems => throw AssertionError(problems.toString), _.item.id)

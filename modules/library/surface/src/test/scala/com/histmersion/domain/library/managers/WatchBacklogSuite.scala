package com.histmersion
package domain.library.managers

import domain.automation.goals.{GoalRecordService, GoalService}
import domain.automation.managers.{Cron, Manager, ManagerService, ManagerState}
import domain.automation.subjects.Goal
import domain.automation.worklists.{QueueItem, QueueService}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.{Citekey, LibraryState}
import domain.library.acquisition.{Work, Worklist, WorklistService}
import domain.library.sources.{ArticleMentions, Body, Passages, SourceService}
import domain.library.workflows.AcquisitionSweep
import domain.automation.workflows.ManagerKindDefinition
import kernel.Newtype
import util.data.exchange.Carried
import util.database.{SharedMemory, SharedState}
import util.identity.{IdentityExchange, Ids, Origin}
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

  test("no legal copy goes to the acquisition list and stops; another failure holds it until its backoff passes"):
    val world = World(
      Map.empty,
      None,
      Map(
        Dois.of("10.5555/zq.none") -> Left(
          NonEmptyVector.one(AcquisitionSweep.Refused.NoLegalCopy(Dois.of("10.5555/zq.none")))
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
    val stopped = ok(world.managers.items(walled, Set(Manager.Item.Status.Stopped)))
    assertEquals(stopped.map(_.target), Vector(Manager.Item.Target("10.5555/zq.none")))
    val held = ok(world.managers.items(walled, Set(Manager.Item.Status.Held)))
    assertEquals(
      held.map(item => (item.target, item.failures)),
      Vector(Manager.Item.Target("10.5555/zq.down") -> Manager.Item.Failures(1))
    )
    assert(held.head.hold.exists(_.until.nonEmpty))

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

object WatchBacklogSuite:
  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-25T10:00:00Z"), ZoneOffset.UTC)
  private def walls: Goal.Slug = Goal.Slug("zq-walls")
  private def tin: Goal.Slug = Goal.Slug("zq-tin")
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

  object Texts extends Newtype[String, Pure]:
    def of(text: QueueItem.Text): String = unwrap(lift.carried(text))

  final class States extends IngestBacklog.States:
    private val held = SharedState(Map.empty[Manager.Item.State, IngestBacklog.Parked])
    def read(state: Manager.Item.State): Either[Problems, IngestBacklog.Parked] =
      held.get().get(state).toRight(NonEmptyVector.one(AcquisitionSweep.Refused.CandidateLimit))
    def written(state: Manager.Item.State, parked: IngestBacklog.Parked): Manager.Item.State =
      val written = Dois.state(parked.doi)
      val _ = held.updateAndGet(_.updated(written, parked))
      written

  final class World(
      spent: Map[Manager.Id, IngestBacklog.Count],
      shared: Option[IngestBacklog.Count],
      refused: Map[Work.Doi, Either[Problems, Citekey]]
  )(using Creator)
      extends SharedCapability:
    private val memory = SharedMemory()
    private val carried = Carried.Site(clock, Ids(clock, Random(11)), origin)
    private val goalState = memory.cell(GoalService.State.empty)
    private val identity = IdentityExchange.InMemory(memory.cell(IdentityExchange.State.empty))
    private val records = GoalRecordService.InMemory(goalState, identity, carried)
    val managers: ManagerService = ManagerService.InMemory(memory.cell(ManagerState.empty), clock)
    val worklist: WorklistService = WorklistService.InMemory(memory.cell(WorklistService.State.empty), clock)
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
      def ingest(doi: Work.Doi)(using Creator, Granted.LibraryWrite): Either[Problems, Citekey] =
        val _ = asked.updateAndGet(_ :+ doi)
        refused.getOrElse(doi, Right(Citekey("zq_ingested")))
    private val ingests = new WatchKind.Ingests:
      def today(manager: Manager.Id, now: Manager.Time): Either[Problems, IngestBacklog.Count] =
        Right(spent.getOrElse(manager, IngestBacklog.Count.none))
      def sharedLeft(now: Manager.Time): Either[Problems, Option[IngestBacklog.Count]] = Right(shared)
      def backlog(manager: Manager.Id): Either[Problems, Option[WatchKind.Waiting]] = Right(None)
    val backlog: WatchBacklog = WatchBacklog(
      managers,
      sources,
      worklist,
      records,
      queues,
      States(),
      ingests,
      Live.fixed(
        IngestBacklog.Settings(
          drainPerTick = IngestBacklog.Count(3),
          autoIngestPerDay = Manager.Config.Count(5),
          retries = Manager.Retries(Manager.Config.Minutes(5), Manager.Config.Minutes(60), Manager.Config.Count(3))
        )
      ),
      clock
    )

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

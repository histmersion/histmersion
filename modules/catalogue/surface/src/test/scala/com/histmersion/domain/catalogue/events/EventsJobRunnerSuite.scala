package com.histmersion
package domain.catalogue.events

import api.jobs.JobDetail
import api.kernel.problem.Problem as WireProblem
import domain.catalogue.evidence.{EventLinkService, EventMatcher}
import domain.catalogue.evidence.passages.Passage
import domain.catalogue.places.{CatalogueState, Place}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.{Problem as KernelProblem, Problems}
import domain.kernel.time.Year
import kernel.boundary.text.Show.shown
import operations.registry.Answers
import util.database.SharedState
import util.identity.Ids
import util.jobs.{Job, JobService}
import util.jobs.verified.Stage
import util.nonempty.NonEmptyVector
import util.runtime.{Live, Scope}

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.Random
import java.util.concurrent.{CountDownLatch, TimeUnit}
import java.util.concurrent.atomic.AtomicReference

import scala.caps.SharedCapability

final class EventsJobRunnerSuite extends FunSuite:
  import EventsJobRunnerSuite.*

  private def whileReading(rig: Rig^, job: Job, action: Job.Control.Action): Unit =
    Scope.supervisedWith(rig) {
      val worker = Scope.fork(rig.drain())
      assert(rig.arrived, "the first part was never read")
      assertEquals(control(rig, rig.jobs(job.id), action).map(_.stage), Right(Stage.Running))
      assertEquals(stage(rig, job), Stage.Running)
      rig.release()
      assertEquals(worker.join(), Right(()))
    }

  private def importing(rig: Rig^): Job =
    rig.runner
      .start(EventsJobRunner.Asked.Import(request, Event.CatalogueInfo.Title("GVP")))(using
        Creator.Manual(Creator.Part.Unrecorded)
      )
      .getOrElse(fail("start"))

  private def control(rig: Rig^, job: Job, action: Job.Control.Action): Either[Problems, Job] =
    rig.runner.controls
      .find(_.definition.kind == job.kind)
      .getOrElse(fail("no control"))
      .control(job, action)

  private def stage(rig: Rig^, job: Job): Stage = rig.jobs(job.id).stage

  test("a pause asked while a part is read stops at the next part, keeps the request, and a resume finishes once"):
    val rig = scriptedRig(closed = true)
    val job = importing(rig)
    whileReading(rig, job, Job.Control.Action.Pause)
    assertEquals(stage(rig, job), Stage.Paused)
    assertEquals(rig.events, Vector(Event.Id("gvp_1"), Event.Id("gvp_2")))
    assertEquals(rig.read, Vector(partA))
    val detail = rig.jobs(job.id).detail.map(raw => readFromString[JobDetail](raw.shown)(using detailCodec))
    assertEquals(detail.flatMap(_.eventImport).map(_.created.shown), Some("2"))
    assertEquals(detail.flatMap(_.events).map(_.shown), Some("GVP events"))
    assertEquals(control(rig, rig.jobs(job.id), Job.Control.Action.Resume).map(_.stage), Right(Stage.Running))
    assertEquals(rig.drain(), Right(()))
    assertEquals(stage(rig, job), Stage.Done)
    assertEquals(rig.events, Vector(Event.Id("gvp_1"), Event.Id("gvp_2"), Event.Id("gvp_3")))
    assertEquals(rig.read, Vector(partA, partB))

  test("a cancel asked while a part is read is applied at the part boundary, never while writing"):
    val rig = scriptedRig(closed = true)
    val job = importing(rig)
    whileReading(rig, job, Job.Control.Action.Cancel)
    assertEquals(stage(rig, job), Stage.Cancelled)
    assertEquals(rig.read, Vector(partA))
    assertEquals(rig.events, Vector(Event.Id("gvp_1"), Event.Id("gvp_2")))
    assertEquals(
      control(rig, rig.jobs(job.id), Job.Control.Action.Resume).left.map(_.toVector),
      Left(Vector(Job.Control.Problem.Refused(job.id, Job.Control.Action.Resume, Job.Control.Refusal.Ended)))
    )

  test("a queued job cannot be paused but is cancelled at once and never runs"):
    val rig = scriptedRig(closed = false)
    val first = importing(rig)
    assertEquals(
      control(rig, first, Job.Control.Action.Pause).left.map(_.toVector),
      Left(Vector(Job.Control.Problem.Refused(first.id, Job.Control.Action.Pause, Job.Control.Refusal.NotStarted)))
    )
    assertEquals(rig.drain(), Right(()))
    assertEquals(stage(rig, first), Stage.Done)
    assertEquals(rig.read, Vector(partA, partB))
    val second = importing(rig)
    assertEquals(control(rig, second, Job.Control.Action.Cancel).map(_.stage), Right(Stage.Cancelled))
    assertEquals(rig.drain(), Right(()))
    assertEquals(stage(rig, second), Stage.Cancelled)

  test("a finished import's report gives the licence and citation of its catalogue, newest report first"):
    val rig = scriptedRig(closed = false)
    val _ = importing(rig)
    assertEquals(rig.drain(), Right(()))
    val newestFirst = rig.jobs.values.toVector.filter(job => Stage.same(one = job.stage, other = Stage.Done))
    assertEquals(
      CatalogueStanding.reported(newestFirst),
      Map(
        Event.Catalogue("gvp") -> CatalogueStanding.Terms(
          Event.CatalogueInfo.Licence("terms"),
          Event.CatalogueInfo.Citation("cite")
        )
      )
    )
    assertEquals(CatalogueStanding.reported(Vector.empty), Map.empty)

  test("a re-derivation cannot be stopped"):
    val rig = scriptedRig(closed = false)
    val job = rig.runner
      .start(EventsJobRunner.Asked.Rederive(EventJobs.RederiveRequest(None, EventJobs.DryRun.DryRun)))(using
        Creator.Manual(Creator.Part.Unrecorded)
      )
      .getOrElse(fail("start"))
    assertEquals(
      control(rig, job, Job.Control.Action.Pause).left.map(_.toVector),
      Left(Vector(Job.Control.Problem.Refused(job.id, Job.Control.Action.Pause, Job.Control.Refusal.NotStoppable)))
    )
    assertEquals(rig.drain(), Right(()))
    assertEquals(stage(rig, job), Stage.Done)

object EventsJobRunnerSuite:
  private def detailCodec: KindlingsJsonValueCodec[JobDetail] = summon[KindlingsJsonValueCodec[JobDetail]]

  def clock: Clock = Clock.fixed(Instant.parse("2026-12-12T10:00:00Z"), ZoneOffset.UTC)

  def scriptedRig(closed: Boolean): Rig^ =
    val observed = Observation(Gate(closed))
    val scripted = Scripted(observed)
    Rig(SharedState(CatalogueState.empty), scripted, Some(observed))

  def partA: EventImportService.Part = EventImportService.Part.lifted("years:-2000..-1")
  def partB: EventImportService.Part = EventImportService.Part.lifted("years:0..100")

  def request: EventJobs.Request = EventJobs.Request(
    provider = Event.Catalogue("gvp"),
    dryRun = EventJobs.DryRun.Apply,
    from = None,
    to = None,
    limit = None,
    area = None,
    minVei = None,
    minMagnitude = None,
    refresh = EventJobs.Refresh.Reuse
  )

  private def record(id: String, year: Long): Event.CatalogueRecord = Event.CatalogueRecord(
    provider = Event.Catalogue("gvp"),
    providerId = Event.CatalogueRecord.ProviderId.lifted(id),
    url = None,
    label = Event.Label.lifted(s"Eruption $id"),
    kind = Event.Kind("eruption"),
    timeSpan = Event.TimeSpan(notBefore = Year.fromLong(year).toOption, notAfter = Year.fromLong(year).toOption),
    central = None,
    plusMinus = None,
    datingMethod = None,
    lat = Some(Place.Lat(36.4)),
    lon = Some(Place.Lon(25.4)),
    vei = None,
    magnitude = None,
    deaths = None,
    historicity = Event.Historicity("attested"),
    description = None,
    names = Vector.empty,
    wikidata = None,
    group = None,
    raw = None
  )

  private def catalogues: Vector[Event.CatalogueInfo] = Vector(
    Event.CatalogueInfo(
      id = Event.CatalogueInfo.Id("gvp"),
      title = Event.CatalogueInfo.Title("GVP"),
      licence = Event.CatalogueInfo.Licence("terms"),
      citation = Event.CatalogueInfo.Citation("cite"),
      home = Event.CatalogueInfo.Home("home")
    )
  )

  private def codec: Event.Geometry.Codec = new Event.Geometry.Codec:
    def parse(document: Event.Geometry) =
      Right(Event.Geometry.Shape(kind = Event.Geometry.Shape.Kind.Point, points = Vector.empty))
    def outline(document: Event.Geometry, tolerance: EventService.GeoTolerance) =
      Left(NonEmptyVector.one(Event.Problem.MalformedGeometry))
    def point(at: Place.Point) = Event.Geometry.lifted("point")

  final class Gate(closed: Boolean):
    private val reached: CountDownLatch = new CountDownLatch(1)
    private val opened: CountDownLatch = new CountDownLatch(if closed then 1 else 0)

    def arrive(): Unit =
      reached.countDown()
      val _ = opened.await(10L, TimeUnit.SECONDS)

    def arrived: Boolean = reached.await(10L, TimeUnit.SECONDS)

    def open(): Unit = opened.countDown()

  final class Observation(val gate: Gate):
    private val reads: AtomicReference[Vector[EventImportService.Part]] = new AtomicReference(Vector.empty)

    def read: Vector[EventImportService.Part] = reads.get()
    def record(part: EventImportService.Part): Unit =
      val _ = reads.updateAndGet(_ :+ part)
      ()

  final class Scripted(observed: Observation) extends EventJobs.Catalogues:

    def registered(provider: Event.Catalogue): Option[EventJobs.Catalogues.Description] =
      Some(EventJobs.Catalogues.Description(floor = None, each = EventJobs.Catalogues.EachImport.NewParts))

    def parts(
        provider: Event.Catalogue,
        query: EventJobs.Catalogues.Query
    ): Either[Problems, Vector[EventImportService.Part]] = Right(Vector(partA, partB))

    def read(
        provider: Event.Catalogue,
        part: EventImportService.Part,
        query: EventJobs.Catalogues.Query
    ): Either[Problems, EventJobs.Catalogues.Page] =
      observed.record(part)
      if part == partA then observed.gate.arrive()
      val records =
        if part == partA then Vector(record("1", -1500L), record("2", -900L)) else Vector(record("3", 50L))
      Right(EventJobs.Catalogues.Page(records = records, refused = Vector.empty, next = None))

    def reread(record: Event.CatalogueRecord): Option[Event.CatalogueRecord] = None

  final class Rig(
      state: SharedState[CatalogueState],
      catalogues: EventJobs.Catalogues^,
      observed: Option[Observation]
  ) extends SharedCapability:
    def arrived: Boolean = observed.exists(_.gate.arrived)
    def release(): Unit = observed.foreach(_.gate.open())
    private val jobState: SharedState[Map[Id[Job], Job]] = SharedState(Map.empty)
    private val service: JobService = JobService.InMemory(jobState, clock, Ids(clock, Random(5)))

    private val answers: Answers = new Answers:
      def wire(problem: KernelProblem): WireProblem =
        WireProblem(WireProblem.Group("event"), WireProblem.Case("Problem"), WireProblem.Text("a problem"))

    private val links: EventLinkService = EventLinkService.InMemory(
      state = state,
      geometry = codec,
      settings = Live.fixed(
        EventLinkService.Settings(
          weights = EventMatcher.Weights(
            km = EventMatcher.Weights.Km.lifted(150.0),
            years = EventMatcher.Weights.Years.lifted(100L),
            name = EventMatcher.Weights.Name.lifted(1.0),
            finding = EventMatcher.Weights.Finding.lifted(0.6),
            minScore = EventMatcher.Weights.MinScore.lifted(0.3),
            minNameChars = EventMatcher.Weights.MinNameChars.lifted(5),
            maxCandidates = EventMatcher.Weights.MaxCandidates.lifted(12),
            sourcesPerName = EventMatcher.Weights.SourcesPerName.lifted(50),
            nearFindingsLimit = EventMatcher.Weights.NearFindingsLimit.lifted(500)
          ),
          passageTimeoutMs = Passage.Source.Search.TimeoutMs.of(2000L)
        )
      )
    )

    private val work: EventJobs = EventJobs(
      store = EventImportService.InMemory(
        state = state,
        geometry = codec,
        clock = clock,
        ids = Ids(clock, Random(7)),
        catalogues = EventsJobRunnerSuite.catalogues
      ),
      catalogues = catalogues,
      links = links,
      settings = Live.fixed(
        EventJobs.Settings(
          catalogues = EventsJobRunnerSuite.catalogues,
          maxYear = Year(2026L),
          defaultLimit = EventJobs.Limit.lifted(1000),
          tolerance = EventMerge.Tolerance(
            km = EventService.Tolerance.Km.lifted(60.0),
            years = EventService.Tolerance.Years.lifted(30L)
          ),
          region = None,
          regionVei = EventJobs.Vei.lifted(0),
          outsideVei = EventJobs.Vei.lifted(0),
          regionMagnitude = EventJobs.Magnitude.lifted(0.0),
          outsideMagnitude = EventJobs.Magnitude.lifted(0.0),
          rederiveBatch = EventJobs.Batch.lifted(10),
          linksBatch = EventJobs.Batch.lifted(10),
          kindOrder = Vector.empty
        )
      ),
      clock = clock
    )

    val runner: EventsJobRunner = EventsJobRunner(service, work, answers)

    val writes: EventsControllers.Writes = EventsControllers.Writes(work, runner)

    def drain(): Either[Problems, Unit] =
      runner.drain()(using Granted.CatalogueRead(Principal.Local), Granted.CatalogueWrite(Principal.Local))

    def jobs: Map[Id[Job], Job] = jobState.get()

    def created: Int = jobState.get().size

    def events: Vector[Event.Id] = state.get().events.keys.toVector.sortBy(Event.Id.rawOf)

    def read: Vector[EventImportService.Part] = observed.fold(Vector.empty)(_.read)

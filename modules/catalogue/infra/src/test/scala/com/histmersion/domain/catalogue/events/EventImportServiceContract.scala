package com.histmersion
package domain.catalogue.events

import domain.catalogue.evidence.EventLinkService
import domain.catalogue.places.Place
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import util.nonempty.NonEmptyVector
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}

abstract class EventImportServiceContract extends FunSuite:
  final protected class Env(val store: EventImportService, val events: EventService, val links: EventLinkService)

  protected def withEnv[A](use: Env => A): A

  protected def clock: Clock = Clock.fixed(Instant.parse("2026-12-12T10:00:00Z"), ZoneOffset.UTC)

  protected val gvpCatalogue: Event.Catalogue = Event.Catalogue("gvp")
  protected val wikidataCatalogue: Event.Catalogue = Event.Catalogue.Wikidata

  protected val catalogues: Vector[Event.CatalogueInfo] = Vector(
    Event.CatalogueInfo(
      id = Event.CatalogueInfo.Id("gvp"),
      title = Event.CatalogueInfo.Title("Smithsonian Global Volcanism Program"),
      licence = Event.CatalogueInfo.Licence("terms of use"),
      citation = Event.CatalogueInfo.Citation("GVP citation"),
      home = Event.CatalogueInfo.Home("gvp-home")
    ),
    Event.CatalogueInfo(
      id = Event.CatalogueInfo.Id("wikidata"),
      title = Event.CatalogueInfo.Title("Wikidata"),
      licence = Event.CatalogueInfo.Licence("CC0"),
      citation = Event.CatalogueInfo.Citation("Wikidata"),
      home = Event.CatalogueInfo.Home("wikidata-home")
    )
  )

  protected def settings: EventJobs.Settings = EventJobs.Settings(
    catalogues = catalogues,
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
    rederiveBatch = EventJobs.Batch.lifted(2),
    linksBatch = EventJobs.Batch.lifted(2),
    kindOrder = Vector(Event.Kind("eruption"))
  )

  protected def eruption(id: String, central: Long, plusMinus: Option[Long], label: String): Event.CatalogueRecord =
    val margin = plusMinus.getOrElse(0L)
    Event.CatalogueRecord(
      provider = gvpCatalogue,
      providerId = Event.CatalogueRecord.ProviderId.lifted(id),
      url = Some(Event.CatalogueRecord.Url.lifted("https://volcano.si.edu/volcano.cfm?vn=212040")),
      label = Event.Label.lifted(label),
      kind = Event.Kind("eruption"),
      timeSpan = Event.TimeSpan(
        notBefore = Some(Year.fromLong(central - margin).getOrElse(fail("year"))),
        notAfter = Some(Year.fromLong(central + margin).getOrElse(fail("year")))
      ),
      central = Some(Event.Central.lifted(central)),
      plusMinus = plusMinus.map(Event.PlusMinus.lifted),
      datingMethod = Some(Event.DatingMethod.lifted("Isotopic: 14C (calibrated)")),
      lat = Some(Place.Lat(36.404)),
      lon = Some(Place.Lon(25.396)),
      vei = Some(Event.CatalogueRecord.Vei.lifted(3)),
      magnitude = None,
      deaths = None,
      historicity = Event.Historicity("attested"),
      description = Some(Event.Description("Confirmed Eruption at Santorini")),
      names = Vector(Event.Names("Santorini eruption")),
      wikidata = None,
      group = Some(Event.CatalogueRecord.Group.lifted("volcano:212040")),
      raw = Some(Event.CatalogueRecord.Raw.lifted(s"""{"Eruption_Number":$id}"""))
    )

  protected def minoan: Event.CatalogueRecord = Event.CatalogueRecord(
    provider = wikidataCatalogue,
    providerId = Event.CatalogueRecord.ProviderId.lifted("Q1053990"),
    url = None,
    label = Event.Label("Minoan eruption"),
    kind = Event.Kind("eruption"),
    timeSpan = Event.TimeSpan(notBefore = Some(Year(-1620L)), notAfter = Some(Year(-1600L))),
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
    names = Vector(Event.Names("Thera eruption")),
    wikidata = Some(Event.Wikidata("Q1053990")),
    group = None,
    raw = None
  )

  protected val minoanEruption: Event.CatalogueRecord =
    eruption(id = "13879", central = -1610L, plusMinus = Some(14L), label = "Eruption of Santorini")
  protected val hieraEruption: Event.CatalogueRecord =
    eruption(id = "13880", central = -197L, plusMinus = None, label = "Eruption of Santorini")
  protected val thiaEruption: Event.CatalogueRecord =
    eruption(id = "13882", central = 46L, plusMinus = None, label = "Eruption of Santorini")

  protected val partA: EventImportService.Part = EventImportService.Part.lifted("years:-2000..-1")
  protected val partB: EventImportService.Part = EventImportService.Part.lifted("years:0..100")

  final protected class Scripted(
      catalogue: Map[Event.Catalogue, Vector[(EventImportService.Part, Vector[Event.CatalogueRecord])]],
      rereading: Event.CatalogueRecord -> Option[Event.CatalogueRecord] = _ => None,
      enrich: Boolean = false
  ) extends EventJobs.Catalogues:
    private val reads: AtomicReference[Vector[EventImportService.Part]] = new AtomicReference(Vector.empty)
    private val enriched: AtomicReference[Vector[Event.CatalogueRecord]] = AtomicReference(Vector.empty)

    def read: Vector[EventImportService.Part] = reads.get()
    def named: Vector[Event.CatalogueRecord] = enriched.get()

    def registered(provider: Event.Catalogue): Option[EventJobs.Catalogues.Description] =
      catalogue
        .get(provider)
        .map(_ => EventJobs.Catalogues.Description(floor = None, each = EventJobs.Catalogues.EachImport.NewParts))

    def parts(
        provider: Event.Catalogue,
        query: EventJobs.Catalogues.Query
    ): Either[Problems, Vector[EventImportService.Part]] =
      Right(catalogue.getOrElse(provider, Vector.empty).map(_._1))

    def read(
        provider: Event.Catalogue,
        part: EventImportService.Part,
        query: EventJobs.Catalogues.Query
    ): Either[Problems, EventJobs.Catalogues.Page] =
      val _ = reads.updateAndGet(_ :+ part)
      Right(
        EventJobs.Catalogues.Page(
          records = catalogue.getOrElse(provider, Vector.empty).find(_._1 == part).fold(Vector.empty)(_._2),
          refused = Vector.empty,
          next = None
        )
      )

    def reread(record: Event.CatalogueRecord): Option[Event.CatalogueRecord] = rereading(record)

    override def withNames(records: Vector[Event.CatalogueRecord]): Vector[Event.CatalogueRecord] =
      enriched.set(records)
      if enrich then records.map(_.modify(_.names).using(_ :+ Event.Names("Enriched alias"))) else records

  final protected class Steering(after: Int, halt: Option[EventJobs.Stop]) extends EventJobs.Control:
    private val progressed = new AtomicInteger(0)
    def stop: Option[EventJobs.Stop] = halt.filter(_ => progressed.get() >= after)
    def progress(note: EventJobs.Progress): Unit =
      val _ = progressed.incrementAndGet()
      ()

  protected def free: EventJobs.Control = Steering(after = 0, halt = None)

  protected def gvpParts(
      records: Vector[Event.CatalogueRecord] = Vector(minoanEruption, hieraEruption, thiaEruption)
  ): Map[Event.Catalogue, Vector[(EventImportService.Part, Vector[Event.CatalogueRecord])]] =
    Map(gvpCatalogue -> Vector(partA -> records.take(2), partB -> records.drop(2)))

  protected def jobs(env: Env, catalogues: EventJobs.Catalogues^): EventJobs^ =
    EventJobs(
      store = env.store,
      catalogues = catalogues,
      links = env.links,
      settings = Live.fixed(settings),
      clock = clock
    )

  protected def request(
      provider: Event.Catalogue,
      refresh: EventJobs.Refresh = EventJobs.Refresh.Reuse,
      limit: Option[Int] = None
  ): EventJobs.Request =
    EventJobs.Request(
      provider = provider,
      dryRun = EventJobs.DryRun.Apply,
      from = None,
      to = None,
      limit = limit.map(EventJobs.Limit.lifted),
      area = None,
      minVei = None,
      minMagnitude = None,
      refresh = refresh
    )

  protected def finished(outcome: Either[Problems, EventJobs.Outcome[EventJobs.Report]]): EventJobs.Report =
    outcome match
      case Right(EventJobs.Outcome.Finished(report)) => report
      case other                                     => fail("the import did not finish: " + other.toString)

  protected def count(value: EventImportService.Count): Int = EventImportService.Count.rawOf(value)

  protected def ids(env: Env)(using Granted.CatalogueRead): Vector[Event.Id] =
    env.events
      .list(Event.Query(filter = Event.Query.Filter(limit = Some(Event.Query.Filter.Limit.lifted(100)))))
      .fold(problems => fail(problems.toString), _.events.map(_.id).sortBy(Event.Id.rawOf))

  protected def entry(env: Env, id: Event.Id)(using Granted.CatalogueRead): Event.Entry =
    env.events.get(id).fold(problems => fail(problems.toString), identity).getOrElse(fail(s"no $id"))

  protected def corrections(env: Env, id: Event.Id)(using Granted.CatalogueRead): Vector[Event.Correction] =
    Event.Correction.Status.values.toVector.flatMap(status =>
      env.events
        .corrections(Some(status), Some(id), EventService.Limit(100), EventService.Offset(0))
        .fold(problems => fail(problems.toString), _.corrections)
    )

  private val minoanId = Event.Id("gvp_13879")
  private val hieraId = Event.Id("gvp_13880")
  private val thiaId = Event.Id("gvp_13882")

  test("only kept applied Wikidata records are enriched before placement"):
    Vector(EventJobs.DryRun.DryRun, EventJobs.DryRun.Apply).foreach { mode =>
      withEnv { env =>
        given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
        given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
        val extra = minoan
          .modify(_.providerId)
          .setTo(Event.CatalogueRecord.ProviderId("Q2"))
          .modify(_.wikidata)
          .setTo(Some(Event.Wikidata("Q2")))
        val catalogue = Scripted(
          Map(wikidataCatalogue -> Vector(partA -> Vector(minoan, extra))),
          enrich = true
        )
        val asked = request(wikidataCatalogue, limit = Some(1)).modify(_.dryRun).setTo(mode)
        val report = finished(jobs(env, catalogue).run(asked, free))
        assertEquals(count(report.kept), 1)
        assertEquals(catalogue.named, if mode == EventJobs.DryRun.Apply then Vector(minoan) else Vector.empty)
        if mode == EventJobs.DryRun.Apply then
          assert(entry(env, ids(env).head).event.names.contains(Event.Names("Enriched alias")))
        else assertEquals(ids(env), Vector.empty)
      }
    }

  test("the eruptions of one volcano stay three events and each part is marked once"):
    withEnv { env =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      val first = Scripted(gvpParts())
      val report = finished(jobs(env, first).run(request(gvpCatalogue), free))
      assertEquals(first.named, Vector.empty)
      assertEquals((count(report.records), count(report.created), count(report.parts)), (3, 3, 2))
      assertEquals(ids(env), Vector(minoanId, hieraId, thiaId))
      assertEquals(
        env.store.partsDone(gvpCatalogue).map(_.size),
        Right(2)
      )
      val minoanEntry = entry(env, minoanId)
      assertEquals(minoanEntry.event.catalogue, Some(gvpCatalogue))
      assertEquals(minoanEntry.event.central, Some(Event.Central(-1610L)))
      assertEquals(minoanEntry.event.createdAt, Some(Event.CreatedAt("2026-12-12T10:00:00Z")))
      val again = Scripted(gvpParts())
      val reused = finished(jobs(env, again).run(request(gvpCatalogue), free))
      assertEquals((count(reused.records), count(reused.created), again.read), (0, 0, Vector.empty))
      val refreshed = Scripted(gvpParts())
      val reread = finished(jobs(env, refreshed).run(request(gvpCatalogue, EventJobs.Refresh.Refresh), free))
      assertEquals((count(reread.created), count(reread.matched)), (0, 3))
      assertEquals(ids(env), Vector(minoanId, hieraId, thiaId))
    }

  test("a Wikidata record of a stored eruption joins it instead of creating an event"):
    withEnv { env =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      val _ = finished(jobs(env, Scripted(gvpParts())).run(request(gvpCatalogue), free))
      val wikidata = Scripted(Map(wikidataCatalogue -> Vector(partA -> Vector(minoan))))
      val report = finished(jobs(env, wikidata).run(request(wikidataCatalogue), free))
      assertEquals((count(report.created), count(report.matched)), (0, 1))
      assertEquals(ids(env), Vector(minoanId, hieraId, thiaId))
      val joined = entry(env, minoanId)
      assertEquals(joined.event.wikidata, Some(Event.Wikidata("Q1053990")))
      assert(joined.event.names.contains(Event.Names("Thera eruption")), joined.event.names.toString)
      assertEquals(joined.event.label, Event.Label("Eruption of Santorini"))
    }

  test("a correction is kept while the catalogue is unchanged, flagged on a change, re-checked and retired"):
    withEnv { env =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Manual(Creator.Part.Unrecorded)
      val _ = finished(jobs(env, Scripted(gvpParts())).run(request(gvpCatalogue), free))
      val mine = Event.Label("Thera, by a person")
      val _ = env.events
        .patch(minoanId, EventImportServiceContract.patchOf(label = Some(mine)))
        .getOrElse(fail("patch"))
      def reimport(label: String): EventJobs.Report =
        val records =
          Vector(minoanEruption.modify(_.label).setTo(Event.Label.lifted(label)), hieraEruption, thiaEruption)
        finished(jobs(env, Scripted(gvpParts(records))).run(request(gvpCatalogue, EventJobs.Refresh.Refresh), free))
      def label: Event.Correction =
        corrections(env, minoanId).find(_.field == Event.Correction.Field.Label).getOrElse(fail("no label correction"))
      val kept = reimport("Eruption of Santorini")
      assertEquals(Event.Correction.Counts.Kept.rawOf(kept.corrections.kept), 1)
      assertEquals(label.status, Event.Correction.Status.Active)
      assertEquals(label.upstreamNow, Some(Event.Correction.Value.Label(Event.Label("Eruption of Santorini"))))
      assertEquals(label.checkedAt, Some(Event.Correction.CheckedAt("2026-12-12T10:00:00Z")))
      assertEquals(entry(env, minoanId).event.label, mine)
      val changed = reimport("Eruption of Thera")
      assertEquals(Event.Correction.Counts.Conflicts.rawOf(changed.corrections.conflicts), 1)
      assertEquals(label.status, Event.Correction.Status.Conflict)
      assertEquals(entry(env, minoanId).event.label, mine)
      val back = reimport("Eruption of Santorini")
      assertEquals(Event.Correction.Counts.Kept.rawOf(back.corrections.kept), 1)
      assertEquals(label.status, Event.Correction.Status.Active)
      val agreed = reimport("Thera, by a person")
      assertEquals(Event.Correction.Counts.Retired.rawOf(agreed.corrections.retired), 1)
      assertEquals(label.status, Event.Correction.Status.Agreed)
      assertEquals(entry(env, minoanId).event.label, mine)
    }

  test("a span and a point kept by hand survive a re-import and drop the catalogue's stated dating"):
    withEnv { env =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Manual(Creator.Part.Unrecorded)
      val _ = finished(jobs(env, Scripted(gvpParts())).run(request(gvpCatalogue), free))
      val span = Event.TimeSpan(notBefore = Some(Year(-200L)), notAfter = Some(Year(-190L)))
      val point = Event.Geometry("""{"type":"Point","coordinates":[25.43,36.39]}""")
      val _ = env.events
        .patch(hieraId, EventImportServiceContract.patchOf(timeSpan = Some(span), geometry = Some(point)))
        .getOrElse(fail("patch"))
      val report =
        finished(jobs(env, Scripted(gvpParts())).run(request(gvpCatalogue, EventJobs.Refresh.Refresh), free))
      assertEquals(Event.Correction.Counts.Kept.rawOf(report.corrections.kept), 2)
      val kept = entry(env, hieraId)
      assertEquals(kept.event.timeSpan, span)
      assertEquals(kept.event.central, None)
      assertEquals(kept.event.geometry.map(GeometryCodec().parse), Some(GeometryCodec().parse(point)))
    }

  test("the limit applies across parts and the parts left are pending"):
    withEnv { env =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      val catalogue = Scripted(gvpParts())
      val report = finished(jobs(env, catalogue).run(request(gvpCatalogue, limit = Some(2)), free))
      assertEquals((count(report.kept), count(report.created), count(report.pending)), (2, 2, 1))
      assertEquals(catalogue.read, Vector(partA))
      assertEquals(ids(env), Vector(minoanId, hieraId))
    }

  test("a pause stops between parts, keeps what was written, and the next run reads only the rest"):
    withEnv { env =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      val first = Scripted(gvpParts())
      jobs(env, first).run(request(gvpCatalogue), Steering(after = 1, halt = Some(EventJobs.Stop.Pause))) match
        case Right(EventJobs.Outcome.Stopped(EventJobs.Stop.Pause, report)) =>
          assertEquals((count(report.created), count(report.parts)), (2, 1))
        case other => fail("expected a pause: " + other.toString)
      assertEquals(first.read, Vector(partA))
      assertEquals(env.store.partsDone(gvpCatalogue).map(_.size), Right(1))
      val resumed = Scripted(gvpParts())
      val report = finished(jobs(env, resumed).run(request(gvpCatalogue), free))
      assertEquals((count(report.created), resumed.read), (1, Vector(partB)))
      assertEquals(ids(env), Vector(minoanId, hieraId, thiaId))
    }

  test("a cancel stops between parts and the parts after it are never read"):
    withEnv { env =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      val catalogue = Scripted(gvpParts())
      jobs(env, catalogue).run(request(gvpCatalogue), Steering(after = 1, halt = Some(EventJobs.Stop.Cancel))) match
        case Right(EventJobs.Outcome.Stopped(EventJobs.Stop.Cancel, _)) => ()
        case other                                                      => fail("expected a cancel: " + other.toString)
      assertEquals(catalogue.read, Vector(partA))
      assertEquals(ids(env), Vector(minoanId, hieraId))
    }

  test("an unknown catalogue is NotFound and an unregistered one Unavailable, with nothing written"):
    withEnv { env =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      val work = jobs(env, EventJobs.Catalogues.unregistered)
      assertEquals(
        work.run(request(gvpCatalogue), free),
        Left(NonEmptyVector.one(Event.Problem.CatalogueUnavailable(gvpCatalogue)))
      )
      assertEquals(
        work.run(request(Event.Catalogue("nowhere")), free),
        Left(
          NonEmptyVector.one(
            Event.Problem.UnknownCatalogue(Event.Catalogue("nowhere"), Vector(gvpCatalogue, wikidataCatalogue))
          )
        )
      )
      assertEquals(ids(env), Vector.empty)
    }

  test("rederive reads the stored records again, refreshes the owned events and keeps the corrections"):
    withEnv { env =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Manual(Creator.Part.Unrecorded)
      val _ = finished(jobs(env, Scripted(gvpParts())).run(request(gvpCatalogue), free))
      val _ = env.events
        .patch(thiaId, EventImportServiceContract.patchOf(label = Some(Event.Label("Thia, by a person"))))
        .getOrElse(fail("patch"))
      val wide = eruption(id = "13879", central = -1610L, plusMinus = Some(50L), label = "Eruption of Santorini")
      val widened = Scripted(
        gvpParts(),
        rereading = record => Option.when(record.providerId == wide.providerId)(wide)
      )
      val dry = jobs(env, widened)
        .rederive(EventJobs.RederiveRequest(Some(gvpCatalogue), EventJobs.DryRun.DryRun), free)
        .getOrElse(fail("dry run"))
      assertEquals((count(dry.records), count(dry.changed), count(dry.fromRaw), count(dry.updated)), (3, 1, 1, 0))
      assertEquals(entry(env, minoanId).event.plusMinus, Some(Event.PlusMinus(14L)))
      val applied = jobs(env, widened)
        .rederive(EventJobs.RederiveRequest(Some(gvpCatalogue), EventJobs.DryRun.Apply), free)
        .getOrElse(fail("rederive"))
      assertEquals((count(applied.changed), count(applied.updated)), (1, 3))
      assertEquals(Event.Correction.Counts.Kept.rawOf(applied.corrections.kept), 1)
      assertEquals(entry(env, minoanId).event.plusMinus, Some(Event.PlusMinus(50L)))
      assertEquals(entry(env, thiaId).event.label, Event.Label("Thia, by a person"))
      assertEquals(applied.examples.map(_.id), Vector(minoanId))
    }

  test("candidates check the selected events in batches and stop between batches"):
    withEnv { env =>
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Creator = Creator.Manual(Creator.Part.Unrecorded)
      val _ = finished(jobs(env, Scripted(gvpParts())).run(request(gvpCatalogue), free))
      val all = EventJobs.CandidatesRequest(EventLinkService.Selection.All, None, None, Event.Query())
      jobs(env, EventJobs.Catalogues.unregistered)
        .candidates(all, Steering(after = 1, halt = Some(EventJobs.Stop.Cancel))) match
        case Right(EventJobs.Outcome.Stopped(_, report)) => assertEquals(count(report.events), 2)
        case other                                       => fail("expected a stop: " + other.toString)
      jobs(env, EventJobs.Catalogues.unregistered).candidates(all, free) match
        case Right(EventJobs.Outcome.Finished(report)) => assertEquals(count(report.events), 3)
        case other                                     => fail("expected the whole run: " + other.toString)
      assertEquals(
        jobs(env, EventJobs.Catalogues.unregistered)
          .candidates(all.modify(_.selection).setTo(EventLinkService.Selection.Due), free)
          .map {
            case EventJobs.Outcome.Finished(report) => count(report.events)
            case EventJobs.Outcome.Stopped(_, _)    => -1
          },
        Right(0)
      )
    }

object EventImportServiceContract:
  def patchOf(
      label: Option[Event.Label] = None,
      timeSpan: Option[Event.TimeSpan] = None,
      geometry: Option[Event.Geometry] = None
  ): Event.Patch =
    Event.Patch(
      label = label,
      kind = None,
      timeSpan = timeSpan,
      historicity = None,
      geometry = geometry.map(Event.Patch.Change.Set(_)),
      placeId = None,
      parentId = None,
      description = None,
      citekey = None,
      scale = None,
      wikidata = None,
      datings = None,
      edges = None,
      participants = None
    )

package com.histmersion.domain.catalogue.gazetteer

import com.histmersion.api.catalogue.gazetteer.{Gazetteer as WireGazetteer, GazetteerOperations}
import com.histmersion.api.jobs.JobInfo
import com.histmersion.domain.catalogue.events.{Event, EventImportService, EventService, EventsJobKinds}
import com.histmersion.domain.catalogue.evidence.passages.Passage
import com.histmersion.domain.catalogue.evidence.{EventLinkService, EventMatcher}
import com.histmersion.domain.catalogue.gazetteer.handlers.GazetteerHandlers
import com.histmersion.domain.catalogue.periods.{PeriodoDataset, PeriodService, PeriodsSources}
import com.histmersion.domain.catalogue.places.CatalogueState
import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.kernel.time.Year
import com.histmersion.kernel.boundary.text.Show.shown
import com.histmersion.operations.grant.{Authorizer, Grant}
import com.histmersion.util.identity.Ids
import com.histmersion.util.jobs.{Job, JobService}
import com.histmersion.util.jobs.verified.Stage
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.runtime.Live
import java.nio.charset.StandardCharsets
import java.security.{MessageDigest, SecureRandom}
import java.time.{Clock, Instant, ZoneOffset}
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import munit.FunSuite
import scala.caps.SharedCapability

final class GazetteerControllersSuite extends FunSuite:

  private val clock: Clock = Clock.fixed(Instant.parse("2026-12-05T10:15:30Z"), ZoneOffset.UTC)

  private val everyone = new Authorizer.Policy:
    def permits(principal: Principal): Set[Grant.Name] =
      Set(Grant.CatalogueRead.name, Grant.CatalogueWrite.name)

  private val authorizer = Authorizer(everyone)

  private def sha256(text: String): String =
    sha256Bytes(text.getBytes(StandardCharsets.UTF_8))

  private def sha256Bytes(bytes: Array[Byte]): String =
    val md = MessageDigest.getInstance("SHA-256")
    bytes.foreach(byte => md.update(byte))
    md.digest().map(b => f"${b & 0xff}%02x").mkString

  private def blob(text: String): Gazetteer.Files.Blob =
    Gazetteer.Files.Blob(
      bytes = text.getBytes(StandardCharsets.UTF_8).toVector,
      sha256 = Gazetteer.Extract.Sha256.lifted(sha256(text)),
      size = Gazetteer.Count.lifted(text.getBytes(StandardCharsets.UTF_8).length.toLong)
    )

  private def pin(
      name: String,
      file: String,
      bytes: Array[Byte],
      features: Long,
      version: String,
      title: String
  ): Gazetteer.Extract =
    Gazetteer.Extract(
      name = Gazetteer.Extract.Name.lifted(name),
      file = Gazetteer.Extract.File.lifted(file),
      sha256 = Gazetteer.Extract.Sha256.lifted(sha256Bytes(bytes)),
      bytes = Gazetteer.Extract.Bytes.lifted(bytes.length.toLong),
      features = Gazetteer.Extract.Features.lifted(features),
      version = Gazetteer.Extract.Version.lifted(version),
      title = Gazetteer.Extract.Title.lifted(title),
      licence = Gazetteer.Extract.Licence.lifted("CC BY 4.0"),
      attribution = Some(Gazetteer.Extract.Attribution.lifted("GeoNames (geonames.org)")),
      url = None
    )

  private val geonamesNdjson: String =
    """{"@id":"https://sws.geonames.org/999000201/","geometry":{"coordinates":[34.60947,40.02191],"type":"Point"},"names":[{"toponym":"Zzgaz Bogazkale"}],"properties":{"kind":"site","title":"Zzgaz Bogazkale","source":"GeoNames (geonames.org), CC BY 4.0"},"type":"Feature"}""" +
      "\n" +
      """{"@id":"https://sws.geonames.org/999000202/","geometry":{"coordinates":[44.9,39.7],"type":"Point"},"links":[{"identifier":"wd:Q999000101","type":"exactMatch"}],"names":[{"toponym":"Zzgaz Yeghegnadzor"}],"properties":{"kind":"site","title":"Zzgaz Yeghegnadzor","source":"GeoNames (geonames.org), CC BY 4.0"},"type":"Feature"}""" +
      "\n"

  private def polygon(lon0: Double, lat0: Double, lon1: Double, lat1: Double): String =
    s"""{"type":"Polygon","coordinates":[[[$lon0,$lat0],[$lon1,$lat0],[$lon1,$lat1],[$lon0,$lat1],[$lon0,$lat0]]]}"""

  private val regions: String =
    s"""{"type":"FeatureCollection","features":[
       |{"@id":"zz_land","type":"Feature","properties":{"title":"Zzland"},
       | "when":{"timespans":[{"start":{"in":"-2000"},"end":{"in":"-1000"}}]},
       | "names":[{"toponym":"Zzland","lang":"en"},{"toponym":"Zzlandia","lang":"la"}],
       | "geometry":${polygon(lon0 = 30, lat0 = 36, lon1 = 40, lat1 = 42)}},
       |{"@id":"zz_march","type":"Feature","properties":{"title":"Zzmarch"},
       | "when":{"timespans":[{"start":{"in":"-1600"},"end":{"in":"-1200"}}]},
       | "names":[{"toponym":"Zzmarch","lang":"en"}],
       | "geometry":${polygon(lon0 = 33, lat0 = 38, lon1 = 36, lat1 = 41)},
       | "relations":[{"relationType":"gvp:broaderPartitive","relationTo":"zz_land"}]},
       |{"@id":"zz_sea","type":"Feature","properties":{"title":"Zzsea"},
       | "geometry":${polygon(lon0 = 20, lat0 = 30, lon1 = 29, lat1 = 35)}}
       |]}""".stripMargin

  private val sites: String =
    """{"type":"FeatureCollection","features":[
      |{"@id":"zz_hill","type":"Feature","properties":{"title":"Zzhill"},
      | "when":{"timespans":[{"start":{"in":"-1650"},"end":{"in":"-1180"}}]},
      | "names":[{"toponym":"Zzhill","lang":"en"},{"toponym":"Zzhügel","lang":"de"}],
      | "geometry":{"type":"Point","coordinates":[34.6,40.0]}},
      |{"@id":"zz_port","type":"Feature","properties":{"title":"Zzport"},
      | "when":{"timespans":[{"start":{"in":"-1400"}}]},
      | "geometry":{"type":"Point","coordinates":[35.5,39.2]}},
      |{"@id":"zz_well","type":"Feature","properties":{"title":"Zzwell"},
      | "geometry":{"type":"Point","coordinates":[34.9,39.7]}},
      |{"@id":"zz_lonely","type":"Feature","properties":{"title":"Zzlonely"},
      | "geometry":{"type":"Point","coordinates":[25.0,32.0]}}
      |]}""".stripMargin

  final private class FakeFiles(
      manifestValue: Gazetteer.Manifest,
      extracts: Map[String, Gazetteer.Files.Blob],
      seeds: Map[String, Gazetteer.Files.Blob],
      drops: Vector[Gazetteer.Files.DroppedFile]
  ) extends Gazetteer.Files,
        SharedCapability:
    def manifest: Either[Problems, Gazetteer.Manifest] = Right(manifestValue)
    def manifestAt: Gazetteer.Files.Where = Gazetteer.Files.Where.lifted("/gaz/manifest.json")
    def extractsWhere: Gazetteer.Files.Where = Gazetteer.Files.Where.lifted("/gaz/extracts")
    def extractAt(file: Gazetteer.Extract.File): Option[Gazetteer.Files.Where] =
      Option.when(extracts.contains(Gazetteer.Extract.File.rawOf(file)))(extractsWhere)
    def extractExpectedWhere(file: Gazetteer.Extract.File): Gazetteer.Files.Where =
      Gazetteer.Files.Where.lifted(s"/gaz/extracts/${Gazetteer.Extract.File.rawOf(file)}")
    def extractBytes(file: Gazetteer.Extract.File): Either[Problems, Option[Gazetteer.Files.Blob]] =
      Right(extracts.get(Gazetteer.Extract.File.rawOf(file)))
    def fetchExtract(url: Gazetteer.Extract.Url, file: Gazetteer.Extract.File): Either[Problems, Unit] =
      Left(
        NonEmptyVector.one(
          GazetteerService.Problem.FetchRefused(url = url, at = extractExpectedWhere(file))
        )
      )
    def dropWhere: Gazetteer.Files.Where = Gazetteer.Files.Where.lifted("/gaz/drop")
    def dropFiles: Either[Problems, Vector[Gazetteer.Files.DroppedFile]] = Right(drops)
    def seedWhere: Gazetteer.Files.Where = Gazetteer.Files.Where.lifted("/gaz/seed")
    def seedEntries: Either[Problems, Vector[Gazetteer.Files.SeedEntry]] =
      Right(
        seeds.keys.toVector.sorted.map(rel =>
          Gazetteer.Files.SeedEntry(
            relative = Gazetteer.Files.Relative.lifted(rel),
            directory = Gazetteer.Files.SeedEntry.Directory.lifted(raw = false)
          )
        )
      )
    def seedBytes(relative: Gazetteer.Files.Relative): Either[Problems, Gazetteer.Files.Blob] =
      seeds.get(Gazetteer.Files.Relative.rawOf(relative)) match
        case Some(found) => Right(found)
        case None        =>
          Left(
            NonEmptyVector.one(
              GazetteerService.Problem.UnreadablePath(
                at = seedWhere,
                damage = GazetteerService.Problem.Text.lifted("no such seed file")
              )
            )
          )

  final private class Rig(
      manifest: Gazetteer.Manifest,
      extracts: Map[String, Gazetteer.Files.Blob],
      seeds: Map[String, Gazetteer.Files.Blob],
      drops: Vector[Gazetteer.Files.DroppedFile]
  ):
    val files: Gazetteer.Files^ = new FakeFiles(manifest, extracts, seeds, drops)
    val gazetteer: GazetteerService = GazetteerService.InMemory(
      AtomicReference(CatalogueState.empty),
      GazetteerService.Site(
        placeholderMin = Geocode.PlaceholderMin(4),
        openStartWindowYears = Gazetteer.WindowYears(300),
        pointAreaKinds = Gazetteer.DefaultPointAreaKinds.toSet,
        batch = GazetteerService.BatchSize(1000)
      )
    )
    val jobs: JobService = JobService.InMemory(
      AtomicReference(Map.empty[Id[Job], Job]),
      clock,
      Ids(clock, SecureRandom())
    )
    val runner: CatalogueJobs = CatalogueJobs(
      jobs = jobs,
      gazetteer = gazetteer,
      files = files,
      periods = PeriodService.InMemory(AtomicReference(PeriodService.State(Vector.empty, Map.empty))),
      periodSources = PeriodsSources(
        seedDocument = () =>
          Left(
            NonEmptyVector.one(
              GazetteerService.Problem.UnreadablePath(
                at = Gazetteer.Files.Where.lifted("/gaz/manifest.json"),
                damage = GazetteerService.Problem.Text.lifted("this suite never loads the period seed")
              )
            )
          ),
        download = _ =>
          Left(
            NonEmptyVector.one(
              GazetteerService.Problem.UnreadablePath(
                at = Gazetteer.Files.Where.lifted("/gaz/manifest.json"),
                damage = GazetteerService.Problem.Text.lifted("this suite never loads the period seed")
              )
            )
          ),
        collections = Vector.empty
      ),
      bounds = PeriodoDataset.Bounds(minYear = Year(-3000000L), maxYear = Year(2100L)),
      clock = clock,
      settings = CatalogueJobs.Settings(
        batch = GazetteerService.BatchSize(1000),
        toleranceKm = GazetteerService.ToleranceKm(10.0),
        pointAreaKinds = Gazetteer.DefaultPointAreaKinds.toSet
      ),
      imports = EventImportService.InMemory(
        AtomicReference(CatalogueState.empty),
        EventImportService.CatalogueReader.none,
        Vector.empty,
        EventLinkService.InMemory(
          AtomicReference(CatalogueState.empty),
          new Event.Geometry.Codec:
            def parse(document: Event.Geometry) = fail("the gazetteer suite never parses geometry")
            def outline(document: Event.Geometry, tolerance: EventService.GeoTolerance) =
              fail("the gazetteer suite never outlines geometry")
          ,
          EventService.Proximity(
            linksKm = EventService.Tolerance.Km(150.0),
            linksYears = EventService.Tolerance.Years(100L),
            findingsLimit = EventService.Limit(12),
            leadsKm = EventService.Tolerance.Km(300.0),
            leadsYears = EventService.Tolerance.Years(100L)
          ),
          settings = Live.fixed(
            EventLinkService.Settings(
              weights = EventMatcher.Weights(
                km = EventMatcher.Weights.Km(1.0),
                years = EventMatcher.Weights.Years(1L),
                name = EventMatcher.Weights.Name(1.0),
                finding = EventMatcher.Weights.Finding(1.0),
                minScore = EventMatcher.Weights.MinScore(0.0),
                minNameChars = EventMatcher.Weights.MinNameChars(0),
                maxCandidates = EventMatcher.Weights.MaxCandidates(10),
                sourcesPerName = EventMatcher.Weights.SourcesPerName(3),
                nearFindingsLimit = EventMatcher.Weights.NearFindingsLimit(12)
              ),
              passageTimeoutMs = Passage.Source.Search.TimeoutMs.of(2000L)
            )
          )
        )
      )
    )
    val controllers: GazetteerControllers = GazetteerControllers(
      gazetteer = gazetteer,
      files = files,
      jobs = jobs,
      runner = runner,
      limits = GazetteerControllers.Limits(
        importBatch = GazetteerService.BatchSize(400),
        toleranceKm = GazetteerService.ToleranceKm(10.0)
      )
    )
    val handlers: GazetteerHandlers = GazetteerHandlers(controllers, authorizer)

  private def emptyRig: Rig^ =
    new Rig(Gazetteer.Manifest(Vector.empty), Map.empty, Map.empty, Vector.empty)

  private def geonamesRig: Rig^ =
    new Rig(
      manifest = Gazetteer.Manifest(
        Vector(
          pin(
            name = "geonames",
            file = "geonames-fixture.ndjson",
            bytes = geonamesNdjson.getBytes(StandardCharsets.UTF_8),
            features = 2L,
            version = "fixture-1",
            title = "GeoNames fixture"
          )
        )
      ),
      extracts = Map("geonames-fixture.ndjson" -> blob(geonamesNdjson)),
      seeds = Map.empty,
      drops = Vector.empty
    )

  private def tgnRig: Rig^ =
    new Rig(
      manifest = Gazetteer.Manifest(
        Vector(
          pin(
            name = "tgn",
            file = "tgn-absent.ndjson.gz",
            bytes = Array.emptyByteArray,
            features = 0L,
            version = "fixture-2",
            title = "TGN absent"
          )
        )
      ),
      extracts = Map.empty,
      seeds = Map.empty,
      drops = Vector.empty
    )

  private def jobOf(rig: Rig^, written: String): Job =
    rig.jobs.find(Id.of[Job](UUID.fromString(written))).toOption.get

  test("sources answers the manifest pins as wire source infos"):
    val rig = geonamesRig
    val answered = rig.handlers.answer(GazetteerOperations.Sources, (), Principal.Local)
    assert(answered.isRight, answered.toString)
    val infos = answered.toOption.get
    assertEquals(infos.map(info => info.key.shown), Vector("geonames"))
    assertEquals(infos.head.pinnedVersion.map(_.shown), Some("fixture-1"))
    assertEquals(infos.head.present.shown, "true")
    assertEquals(infos.head.file.map(_.shown), Some("/gaz/extracts"))

  test("load refuses an unknown source listing the available kinds"):
    val rig = emptyRig
    val refused =
      rig.handlers.answer(GazetteerOperations.Load, (WireGazetteer.Source("nowhere"), None), Principal.Local)
    val text = refused.left.toOption.get.toVector.map(p => GazetteerAnswers.entryOf(p).text.shown).mkString
    assertEquals(text, "unknown gazetteer source 'nowhere' (available: geonames, wikidata, lpf, tgn)")

  test("import answers the counts of an inline LPF collection"):
    val rig = emptyRig
    val answered = rig.handlers.answer(
      GazetteerOperations.Import,
      (None, None, None, GazetteerOperations.Document.lift.carried(RawText.lifted(regions))),
      Principal.Local
    )
    assert(answered.isRight, answered.toString)
    val result = answered.toOption.get
    assertEquals(result.places.shown, "3")
    assertEquals(result.names.shown, "4")
    assertEquals(result.relations.shown, "1")
    assertEquals(result.failed.size, 0)

  test("rebuild answers the place counts after an import"):
    val rig = emptyRig
    val imported = rig.handlers.answer(
      GazetteerOperations.Import,
      (None, None, None, GazetteerOperations.Document.lift.carried(RawText.lifted(regions))),
      Principal.Local
    )
    assert(imported.isRight, imported.toString)
    val rebuilt = rig.handlers.answer(GazetteerOperations.Rebuild, (), Principal.Local)
    assert(rebuilt.isRight, rebuilt.toString)
    val result = rebuilt.toOption.get
    assertEquals(result.places.shown, "3")
    assertEquals(result.unlocated.shown, "0")

  test("a dry load of a pinned extract runs to done as a job"):
    given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
    given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
    val rig = geonamesRig
    val answered =
      rig.handlers.answer(GazetteerOperations.Load, (WireGazetteer.Source("geonames"), None), Principal.Local)
    assert(answered.isRight, answered.toString)
    val info = answered.toOption.get
    assertEquals(info.status.shown, "queued")
    assertEquals(info.kind.shown, "init")
    val _ = rig.runner.drain()
    val job = jobOf(rig, info.id.shown)
    assertEquals(job.stage.toString, "Done")
    assert(
      job.progress.exists(note => note.shown.startsWith("dry run of geonames: geonames fixture-1: 2 records")),
      job.progress.toString
    )
    assert(job.progress.exists(note => note.shown.contains("2 new place(s)")), job.progress.toString)

  test("a load of a missing pinned extract fails the job with ExtractMissing"):
    given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
    given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
    val rig = tgnRig
    val answered = rig.handlers.answer(
      GazetteerOperations.Load,
      (WireGazetteer.Source("tgn"), Some(WireGazetteer.Apply(literal = true))),
      Principal.Local
    )
    assert(answered.isRight, answered.toString)
    val info = answered.toOption.get
    val _ = rig.runner.drain()
    val job = jobOf(rig, info.id.shown)
    assertEquals(job.stage.toString, "Failed")
    assertEquals(job.progress.map(_.shown), Some("nothing to do"))
    val text = job.problems.toVector.flatMap(_.toVector).map(_.text.shown).mkString
    assert(
      text.startsWith("fetch tgn: tgn fixture-2: tgn-absent.ndjson.gz is not at /gaz/extracts/tgn-absent.ndjson.gz"),
      text
    )
    assert(text.contains("its pin has no download url"), text)

  test("build-hierarchy runs as a job and reports the edges"):
    given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
    given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
    val rig = emptyRig
    val importedRegions = rig.handlers.answer(
      GazetteerOperations.Import,
      (None, None, None, GazetteerOperations.Document.lift.carried(RawText.lifted(regions))),
      Principal.Local
    )
    val importedSites = rig.handlers.answer(
      GazetteerOperations.Import,
      (Some(WireGazetteer.Kind("site")), None, None, GazetteerOperations.Document.lift.carried(RawText.lifted(sites))),
      Principal.Local
    )
    assert(importedRegions.isRight, importedRegions.toString)
    assert(importedSites.isRight, importedSites.toString)
    val answered = rig.handlers.answer(GazetteerOperations.BuildHierarchy, (), Principal.Local)
    assert(answered.isRight, answered.toString)
    val result = answered.toOption.get
    val _ = rig.runner.drain()
    val job = jobOf(rig, result.job.shown)
    assertEquals(job.kind.shown, "places-hierarchy")
    assertEquals(job.stage.toString, "Done")
    assert(job.progress.exists(note => note.shown.contains("edges from")), job.progress.toString)
    assert(job.progress.exists(note => note.shown.contains("polygons")), job.progress.toString)

  test("events-import is the stoppable job kind and its control pauses a running job and cancels it"):
    val rig = emptyRig
    val creator = Creator.Manual(Creator.Part.Unrecorded)
    assertEquals(EventsJobKinds.EventsImport.stoppable, Job.Kinds.Stoppable.Yes)
    assertEquals(EventsJobKinds.EventsImport.kind.shown, "events-import")
    val created = rig.jobs
      .create(kind = Job.Kind.lift.carried(JobInfo.Kind.EventsImport), creator = creator, detail = None)
      .getOrElse(fail("create"))
    assertEquals(created.stage.toString, "Queued")
    val queuedPause = rig.runner.control(created, Job.Control.Action.Pause)
    assert(queuedPause.isLeft, queuedPause.toString)
    val queuedResume = rig.runner.control(created, Job.Control.Action.Resume)
    assert(
      queuedResume.left.toOption.exists(_.exists {
        case Job.Control.Problem.Refused(_, _, Job.Control.Refusal.NotPaused) => true
        case _                                                                => false
      }),
      queuedResume.toString
    )
    val running = rig.jobs
      .transition(job = created.id, expected = Stage.Queued, to = Stage.Running)
      .getOrElse(fail("running"))
    val paused = rig.runner.control(running, Job.Control.Action.Pause)
    assert(paused.isRight, paused.toString)
    val cancelled = rig.runner.control(running, Job.Control.Action.Cancel).getOrElse(fail("cancel"))
    assertEquals(cancelled.stage.toString, "Cancelled")
    val ended = rig.runner.control(cancelled, Job.Control.Action.Pause)
    assert(
      ended.left.toOption.exists(_.exists {
        case Job.Control.Problem.Refused(_, _, Job.Control.Refusal.Ended) => true
        case _                                                            => false
      }),
      ended.toString
    )

  test("the rederive and candidates job kinds are registered and refuse control"):
    val rig = emptyRig
    val creator = Creator.Manual(Creator.Part.Unrecorded)
    assertEquals(
      EventsJobKinds.staticControls.map(control => control.definition.kind.shown).sorted,
      Vector("events-candidates", "events-rederive")
    )
    EventsJobKinds.staticControls.foreach { control =>
      assertEquals(control.definition.stoppable, Job.Kinds.Stoppable.No)
    }
    val rederive = rig.jobs
      .create(kind = Job.Kind.lift.carried(JobInfo.Kind.EventsRederive), creator = creator, detail = None)
      .getOrElse(fail("create"))
    val control = EventsJobKinds.staticControls.find(_.definition.kind == rederive.kind) match
      case Some(found) => found
      case None        => fail("control")
    val refused = control.control(rederive, Job.Control.Action.Pause)
    assert(
      refused.left.toOption.exists(_.exists {
        case Job.Control.Problem.Refused(_, _, Job.Control.Refusal.NotStoppable) => true
        case _                                                                   => false
      }),
      refused.toString
    )

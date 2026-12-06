package com.histmersion.server

import com.histmersion.api.kernel.BuildId
import com.histmersion.api.settings.instance.{About, Info}
import com.histmersion.config.settings.{LayeredSettings, Layers, ReferenceConf, Ui}
import com.histmersion.config.library.IngestConfig
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.paging.Paging
import com.histmersion.domain.library.ingest.{Converter, Ingest, Originals, StoredOriginals, Worker}
import com.histmersion.util.storage.{Files, Location}
import com.histmersion.domain.library.LibraryState
import com.histmersion.domain.library.citations.{Articles, CitationService, Cited}
import com.histmersion.domain.library.findings.FindingService
import com.histmersion.domain.library.notes.stored.NoteYaml
import com.histmersion.domain.library.sources.{ArticleMentions, Body, Passages, Source, SourceService}
import com.histmersion.domain.personal.{
  Bookmark,
  BookmarkService,
  Note,
  NoteService,
  Personal,
  ReadingService,
  ReadMark,
  Target
}
import com.histmersion.kernel.Secret
import com.histmersion.operations.registry.Mcp
import com.histmersion.util.database.Schema
import com.histmersion.util.http.{Http, HttpProblem}
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.identity.{Ids, Origin, Readables, Referables, Reference}
import com.histmersion.util.jobs.{Job, JobService}
import com.histmersion.util.runtime.{Graph, Live}
import com.histmersion.util.ocr.ConverterSupervisor
import com.histmersion.util.settings.{Access, Reload, Restarter, Roles, SettingsFile}
import java.time.{Clock, Instant, ZoneOffset}
import org.ekrich.config.ConfigFactory
import java.util.Random
import java.util.concurrent.atomic.AtomicReference

final case class TestComposition(
    reference: String,
    trusted: Vector[Access.Network],
    trustedAs: Roles.Name,
    keyed: TestComposition.Keyed = TestComposition.Keyed(Vector.empty, None),
    mcpLimits: Mcp.Limits = TestComposition.mcpLimits,
    ingestItems: Ingest.Queue.Items = TestComposition.noItems
):
  val library: AtomicReference[LibraryState] = AtomicReference(LibraryState.empty)

  def composition: Composition^ = memory(TestComposition.noConverter)

  def converting(converter: Converter): Composition^ = memory(converter)

  def supervising(supervisor: ConverterSupervisor): Composition^ = memory(TestComposition.noConverter, supervisor)

  private def memory(
      converter: Converter,
      supervisor: ConverterSupervisor = ConverterSupervisor.none
  ): Composition^ =
    val originals =
      StoredOriginals(originals = Files.inMemory(Location.IngestOriginals), acquired = Files.inMemory(Location.Spool))
    val sources = SourceService.InMemory(
      library,
      SourceService.Site(
        clock = TestComposition.clock,
        passages = TestComposition.passages,
        fullText = Body.Length(60000),
        chunk = Body.Length(4000),
        mentions = ArticleMentions.none,
        ids = Ids(TestComposition.clock, Random(7)),
        origin = TestComposition.origin
      )
    )
    serving(
      sources = sources,
      findings = FindingService.InMemory(library, sources),
      citations = CitationService.InMemory(
        library,
        CitationService.Site(
          sources = sources,
          articles = Articles.none,
          depth = Cited.Graph.Depth(2),
          deepest = Cited.Graph.Depth(4)
        )
      ),
      originals = originals,
      items = ingestItems,
      converter = converter,
      supervisor = supervisor
    )

  def serving(
      sources: SourceService,
      findings: FindingService,
      citations: CitationService,
      originals: Originals = StoredOriginals(
        originals = Files.inMemory(Location.IngestOriginals),
        acquired = Files.inMemory(Location.Spool)
      ),
      items: Ingest.Queue.Items = TestComposition.noItems,
      converter: Converter = TestComposition.noConverter,
      supervisor: ConverterSupervisor = ConverterSupervisor.none
  ): Composition^ =
    val layers = Layers
      .of(reference, Layers.UserFile.none, Map.empty)
      .fold(problem => throw AssertionError(problem.toString), identity)
    val ingest =
      IngestConfig
        .settings(layers.resolved.withFallback(ConfigFactory.parseString(LibraryOracleServer.bundled)).resolve())
        .fold(problem => throw AssertionError(problem.toString), identity)
    val file = SettingsFile.InMemory(AtomicReference(None))
    val settings = LayeredSettings(layers, ReferenceConf.of(reference).catalogue, file)
    val jobs = JobService.InMemory(
      AtomicReference(Map.empty[Id[Job], Job]),
      TestComposition.clock,
      Ids(TestComposition.clock, Random(5))
    )
    val queued = Ingest.Queue(sources, originals, jobs, items, ingest.limits.uploadBytes)
    val queue = Worker(queued, sources, originals, jobs, converter)
    Composition(
      settings = settings,
      access = Access(
        trusted = trusted,
        authenticated = keyed.networks,
        refused = Vector.empty,
        proxies = Vector.empty,
        hosts = Vector.empty,
        origins = Vector.empty,
        key = keyed.key
      ),
      roles = Roles
        .of(TestComposition.roles, trustedAs, ServerPolicy.known)
        .fold(problems => throw AssertionError(problems.toString), identity),
      info = Info(Info.Name("Histmersion"), Info.Version("test")),
      build = About.Build(
        version = Info.Version("test"),
        gitCommit = None,
        commitDate = None,
        dirty = About.Build.Dirty(literal = false),
        licence = Some(About.Build.Licence("AGPL-3.0-or-later")),
        sourceUrl = Some(About.Build.Source("https://github.com/histmersion/histmersion"))
      ),
      schema = Schema.Version("116"),
      jobs = jobs,
      ui = bundledUi,
      webBuild = TestComposition.build,
      sessions = TestComposition.sessions,
      bookmarks = BookmarkService.InMemory(AtomicReference(Map.empty[Id[Bookmark], Bookmark]), TestComposition.site),
      notes = NoteService.InMemory(
        AtomicReference(Map.empty[Id[Note], Note]),
        NoteService.Site(
          clock = TestComposition.clock,
          ids = Ids(TestComposition.clock, Random(23)),
          origin = TestComposition.origin,
          referables = Referables.none
        )
      ),
      reading = ReadingService.InMemory(
        AtomicReference(Map.empty[(Personal.Owner, Reference.Kind, Target.Key), ReadMark]),
        ReadingService.Site(
          clock = TestComposition.clock,
          ids = Ids(TestComposition.clock, Random(29)),
          origin = TestComposition.origin,
          referables = Referables.none,
          readables = Readables.none
        )
      ),
      listLimit = Live.fixed(Paging.Size(200)),
      noteLength = Live.fixed(Note.Length(50000)),
      mcpLimits = Live.fixed(mcpLimits),
      sources = sources,
      originals = originals,
      ingestQueue = queue,
      uploadLimit = ingest.limits.uploadBytes,
      findings = findings,
      citations = citations,
      sourceNotes = NoteYaml(),
      doiResolver = Source.Doi.Resolver("https://doi.org/"),
      reloading = Reloading(Graph[Layers, Http^{}](layers, TestComposition.clock), settings, Reload.Drain(0L))(using
        TestComposition.offline
      ),
      restarter = Restarter.manual,
      converterSupervisor = supervisor
    )

  def bundledUi: Ui =
    val stream = getClass.getClassLoader.getResourceAsStream("reference.conf")
    val bundled =
      try String(stream.readAllBytes(), "UTF-8")
      finally stream.close()
    Layers
      .of(bundled, Layers.UserFile.none, Map.empty)
      .flatMap(layers => Ui.of(layers.resolved))
      .fold(problem => throw AssertionError(problem.toString), identity)

object TestComposition:
  def noConverter: Converter = new Converter:
    def convert(original: Originals.Download, quality: Converter.Quality): Either[Problems, Converter.Document] =
      Left(NonEmptyVector.one(Converter.Problem.Refused))

  def noItems: Ingest.Queue.Items = new Ingest.Queue.Items:
    def check(item: Ingest.Item): Either[Problems, Unit] =
      Left(NonEmptyVector.one(Ingest.Problem.MissingItem(item)))

  final case class Keyed(networks: Vector[Access.Network], key: Option[Secret[Access.Written]])

  def offline: Http = Http.scripted(request => Left(NonEmptyVector.one(HttpProblem.Malformed(request.url))))

  def mcpLimits: Mcp.Limits = Mcp.Limits(Mcp.ResultMaxChars(100000), Mcp.ArgumentsMaxChars(67108864))

  def owner: Roles.Name = Roles.Name("owner")
  def reader: Roles.Name = Roles.Name("reader")

  def build: BuildId = BuildId("0123456789abcdef0123456789abcdef")

  def sessions: SessionKey =
    SessionKey(SessionKey.Material.of("a test's session secret"), () => SessionKey.Material.of("a nonce"))

  def roles: Map[Roles.Name, Vector[Roles.Permission]] = Map(
    owner -> Vector(Roles.Permission.every),
    reader -> Vector(Roles.Permission("instance.read"), Roles.Permission("settings.read")),
    Roles.anonymousRole -> Vector(Roles.Permission("instance.read"))
  )

  def clock: Clock = Clock.fixed(Instant.parse("2026-12-05T10:15:30Z"), ZoneOffset.UTC)

  def passages: Passages.Limits =
    Passages.Limits(
      shown = Passages.Count(10),
      maxShown = Passages.Count(50),
      context = Body.Length(600),
      maxContext = Body.Length(3000),
      maxMatches = Passages.Count(10000),
      time = Passages.Millis(2000L)
    )

  def origin: Id[Origin] = Id.v7[Origin](Instant.parse("2026-12-05T10:00:00Z"), Id.Random(high = 1L, low = 2L))

  def site: BookmarkService.Site =
    BookmarkService.Site(clock = clock, ids = Ids(clock, Random(17)), origin = origin, referables = Referables.none)

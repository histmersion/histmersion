package com.histmersion
package server

import config.library.{
  AcquirePolicyConfig,
  AcquisitionConfig,
  AutoEnrichConfig,
  CandidateLimitsConfig,
  CandidateSweepConfig,
  CurrencyConfig,
  OpenWorkConfig,
  RecheckConfig,
  SeedingConfig
}
import config.plugins.FetchChainConfig
import domain.automation.subjects.Approval
import config.settings.Layers
import domain.kernel.problem.Problems
import domain.library.acquisition.ChainFetching
import domain.library.workflows.{AutoEnrich, CurrencyCheck}
import util.http.Http
import util.nonempty.NonEmptyVector
import util.runtime.{Graph, Hot, Plan}
import util.settings.Setting

import api.kernel.Markdown
import api.library.Citekey as WireCitekey
import api.media.assets.{Asset as WireAsset, FigureText, Iiif as WireIiif}
import config.library.OcrConfig
import domain.automation.worklists.{QueueControllers, QueueHandlers}
import domain.library.{LibraryControllers, LibraryHandlers, WritingControllers}
import domain.library.{QueryControllers, QueryHandlers}
import domain.library.{SearchControllers, SearchHandlers}
import domain.library.acquisition.UpstreamQuotaService
import domain.library.acquisition.{
  AcquireControllers,
  AcquireRoutes,
  Acquiring,
  AcquisitionControllers,
  AcquisitionFacts,
  AcquisitionHandlers,
  Attempt,
  AttemptService,
  BrowserAcquiring,
  CandidateService,
  CoreQuota,
  Discovery,
  DiscoveryControllers,
  DiscoveryRoutes,
  Fetching,
  OpenWorkControllers,
  Recheck,
  RecheckControllers,
  Rechecking,
  RecheckRoutes,
  Retraction,
  Searching,
  Sweeping,
  Verdict,
  WorklistService
}
import domain.library.agents.LibraryAgentTools
import domain.library.checks.CheckService as SourceChecks
import domain.library.citations.{Articles, CitationService}
import domain.library.collections.{Collections, CollectionsControllers, PluginCollections, Routes as CollectionsRoutes}
import domain.library.findings.FindingService
import domain.library.formatting.{FormatControllers, MarkdownParser}
import domain.library.ingest.{Controllers as IngestControllers, Handlers as IngestHandlers, Ingest, Originals, Upload}
import domain.library.ingest.{CorpusDocuments, Worker}
import domain.library.managers.{IngestBacklog, Seeding, WatchBacklog, WatchKind}
import domain.library.notes.{NoteFiles, NoteImportService, NotePublication, SourceNote}
import domain.library.page.SourcePages
import domain.library.query.QueryService
import domain.library.search.{Histogram, Search, SearchService, SourcePlacesService}
import domain.library.sources.{Source, SourceService}
import domain.library.workflows.acquire.BacklogLegal
import domain.media.assets.{FigureControllers, FigureHandlers}
import domain.media.covers.{CoverRun, SourcePictures}
import kernel.boundary.markdown.MarkdownHtml
import server.views.PictureViews
import util.database.{Savepoints, SharedTransactor}
import util.jobs.JobsControllers
import util.plugins.ProviderCalled
import util.plugins.guard.Guarded
import util.runtime.Live
import util.storage.Files
import util.runtime.Response as StreamResponse
import api.automation.worklists.QueueOperations
import api.kernel.operation.{Catalogue, Command, Operation, Projection}
import api.library.{LibraryOperations, SourceFiles}
import api.library.acquisition.{AcquireOperations, AcquisitionOperations, DiscoveryOperations, RecheckOperations}
import api.library.collections.CollectionsOperations
import api.library.ingest.IngestOperations
import api.library.notes.SeedOperations
import api.library.query.QueryOperations
import api.library.search.SearchOperations
import api.media.assets.AssetOperations
import operations.registry.{Handlers, OperationReference, Tool}
import hearth.kindlings.di.DI
import scribe.Logger
import sttp.shared.Identity
import sttp.tapir.server.ServerEndpoint
import sttp.tapir.server.netty.sync.NettySyncServerOptions
import java.time.{Clock, Duration}
import scala.caps.SharedCapability

final class LibraryComposition(
    val media: MediaComposition,
    private val clock: Clock,
    private val mediaTransactions: SharedTransactor & Savepoints,
    private val acquisitionClock: Clock,
    val acquirePolicy: Live[Acquiring.Policy],
    val acquisitionGeneration: Live[Option[Attempt.Generation]],
    val acquisitionPlan: Option[AcquisitionWiring.Inputs] = None,
    val attempts: AttemptService,
    val autoEnrichSettings: Option[Live[AutoEnrich.Settings]] = None,
    val backlogSettings: Option[IngestBacklog.Settings] = None,
    val candidateLimits: Live[CandidateService.Limits],
    val candidates: CandidateService,
    val citations: CitationService,
    private val collectionCallBudget: Duration = Duration.ofSeconds(60L),
    val coreLimits: Live[CoreQuota.Limits],
    val currencySettings: Option[Live[CurrencyCheck.Settings]] = None,
    val discovery: Discovery,
    val doiResolver: Source.Doi.Resolver,
    val fetching: Fetching,
    val findings: FindingService,
    val goalPlanning: Option[GoalPlanningWiring.Inputs] = None,
    val ingestQueue: Worker,
    val mediaImportTargets: ImportCatalogue,
    val ocrParallelism: OcrConfig.Parallelism = OcrConfig.Parallelism(1),
    val originals: Originals,
    val query: QueryService,
    val recheckSchedule: Live[Recheck.Schedule],
    val recheckSettings: Live[Recheck.Settings],
    val retractions: Retraction.Mirror,
    val search: SearchService,
    val searchLimits: Search.Limits,
    val searching: Searching,
    val seedSettings: Option[Live[Seeding.Settings]] = None,
    val sourceArticles: Articles,
    val sourceChecks: SourceChecks,
    val sourceNotes: SourceNote.Format,
    val sourcePlaces: SourcePlacesService,
    val sources: SourceService,
    val sweepSettings: Live[Sweeping.Settings],
    val timeline: Histogram.Limits,
    val uploadLimit: Upload.Size,
    val upstreamQuotas: UpstreamQuotaService,
    val verdictSettings: Live[Verdict.Settings],
    val watchSettings: Option[WatchKind.Settings] = None,
    val worklist: WorklistService
) extends SharedCapability:
  export media.{
    admitted as _,
    endpoints as _,
    listing as _,
    options as _,
    references as _,
    requirements as _,
    served as _,
    servedWith as _,
    tools as _,
    *
  }
  private[server] def options: NettySyncServerOptions = media.options
  private[server] def admitted[Op[_, _]](
      catalogue: Catalogue[Op],
      handlers: Handlers[Op]^
  )(using transport: StreamResponse.Transport): Vector[ServerEndpoint[Any, Identity]] =
    media.admitted(catalogue, handlers)
  private[server] def servedWith(
      rest: Vector[ServerEndpoint[Any, Identity]],
      offered: Vector[Tool],
      pages: Vector[ServerEndpoint[Any, Identity]]
  ): Vector[ServerEndpoint[Any, Identity]] =
    media.servedWith(rest = rest, offered = offered, pages = pages)
  private[server] def endpoints(using
      transport: StreamResponse.Transport = StreamResponse.Transport.unavailable
  ): Vector[ServerEndpoint[Any, Identity]] =
    val limit: BodyCap.Limit = BodyCap.Limit.lift.carried(uploadLimit)
    media.endpoints ++
      admitted[SeedOperations](SeedOperations, seedHandlers) ++
      admitted[AcquisitionOperations](AcquisitionOperations, acquisitionHandlers) ++
      admitted[QueueOperations](QueueOperations, queueHandlers) ++
      admitted[LibraryOperations](LibraryOperations, libraryHandlers) ++
      admitted[SearchOperations](SearchOperations, searchHandlers) ++
      admitted[QueryOperations](QueryOperations, queryHandlers) ++
      admitted[AssetOperations](AssetOperations, figureHandlers) ++
      admitted[IngestOperations](IngestOperations, ingestHandlers).map(BodyCap.Limit.bounded(limit, _)) ++
      admitted[RecheckOperations](RecheckOperations, recheckHandlers) ++
      admitted[DiscoveryOperations](DiscoveryOperations, discoveryHandlers) ++
      admitted[AcquireOperations](AcquireOperations, acquireHandlers) ++
      admitted[CollectionsOperations](CollectionsOperations, collectionsHandlers)
  private[server] def tools: Vector[Tool] =
    media.tools ++
      registry.tools[SeedOperations](SeedOperations, Tool.Rendering.of(SeedOperations)) ++
      registry.tools[QueueOperations](QueueOperations, Tool.Rendering.of(QueueOperations)) ++
      registry.tools[LibraryOperations](LibraryOperations, Tool.Rendering.of(LibraryOperations)) ++
      registry.tools[IngestOperations](IngestOperations, Tool.Rendering.of(IngestOperations)) ++
      registry.tools[SearchOperations](SearchOperations, Tool.Rendering.of(SearchOperations)) ++
      registry.tools[QueryOperations](QueryOperations, Tool.Rendering.of(QueryOperations)) ++
      registry.tools[AssetOperations](AssetOperations, Tool.Rendering.of(AssetOperations)) ++
      registry.tools[AcquisitionOperations](AcquisitionOperations, Tool.Rendering.of(AcquisitionOperations)) ++
      registry.tools[RecheckOperations](RecheckOperations, Tool.Rendering.of(RecheckOperations)) ++
      registry.tools[DiscoveryOperations](DiscoveryOperations, Tool.Rendering.of(DiscoveryOperations)) ++
      registry.tools[AcquireOperations](AcquireOperations, Tool.Rendering.of(AcquireOperations)) ++
      registry.tools[CollectionsOperations](CollectionsOperations, Tool.Rendering.of(CollectionsOperations))
  private[server] def references: Vector[OperationReference] =
    media.references ++
      registry.references(SeedOperations) ++
      registry.references(QueueOperations) ++
      registry.references(LibraryOperations) ++
      registry.references(SearchOperations) ++
      registry.references(QueryOperations) ++
      registry.references(AssetOperations) ++
      registry.references(IngestOperations) ++
      registry.references(AcquisitionOperations) ++
      registry.references(RecheckOperations) ++
      registry.references(DiscoveryOperations) ++
      registry.references(AcquireOperations) ++
      registry.references(CollectionsOperations)
  lazy val listing: Command.Listing = Command.Listing(
    media.listing.commands ++
      registry.commands[SeedOperations](SeedOperations) ++
      registry.commands[QueueOperations](QueueOperations) ++
      registry.commands[LibraryOperations](
        SourceFiles(Projection.Note.Size.lift.carried(assetLimit))
      ) ++
      registry.commands[IngestOperations](IngestOperations) ++
      registry.commands[SearchOperations](SearchOperations) ++
      registry.commands[QueryOperations](QueryOperations) ++
      registry.commands[AssetOperations](AssetOperations) ++
      registry.commands[AcquisitionOperations](AcquisitionOperations) ++
      registry.commands[RecheckOperations](RecheckOperations) ++
      registry.commands[DiscoveryOperations](DiscoveryOperations) ++
      registry.commands[AcquireOperations](AcquireOperations) ++
      registry.commands[CollectionsOperations](CollectionsOperations)
  )
  lazy val requirements: Operation.Requirements = Operation.Requirements(
    media.requirements.all ++ SeedOperations.requirements ++ QueueOperations.requirements ++
      LibraryOperations.requirements ++ IngestOperations.requirements ++ SearchOperations.requirements ++
      QueryOperations.requirements ++ AssetOperations.requirements ++ AcquisitionOperations.requirements ++
      RecheckOperations.requirements ++ DiscoveryOperations.requirements ++ AcquireOperations.requirements ++
      CollectionsOperations.requirements
  )
  private[server] def served(using
      transport: StreamResponse.Transport = StreamResponse.Transport.unavailable
  ): Vector[ServerEndpoint[Any, Identity]] =
    servedWith(rest = endpoints, offered = tools, pages = Vector.empty)
  lazy val acquireControllers: AcquireControllers = AcquireControllers(acquiring)
  lazy val acquireHandlers: AcquireRoutes = AcquireRoutes(acquireControllers, authorizer)
  lazy val acquiring: Acquiring = Acquiring(
    sources,
    discovery,
    fetching,
    ingestQueue,
    acquirePolicy,
    BrowserAcquiring(worklist, attempts, fetching, acquisitionClock)
  )
  lazy val acquisitionAbout: AcquisitionAbout =
    AcquisitionAbout(rechecking, upstreamQuotas, coreLimits, recheckSettings, recheckSchedule, verdictSettings)
  lazy val acquisitionControllers: AcquisitionControllers = AcquisitionControllers(
    worklist,
    candidates,
    attempts,
    acquisitionClock,
    verdictSettings,
    acquisitionGeneration,
    candidateLimits,
    AcquisitionFacts(sources, worklist, attempts),
    OpenWorkControllers(openWork, decisionModes),
    contributions
  )
  lazy val acquisitionHandlers: AcquisitionHandlers = AcquisitionHandlers(acquisitionControllers, authorizer)
  lazy val backlogDrains: BacklogDrains = BacklogDrains()
  def backlogWork(backlog: WatchBacklog): BacklogDrains.Drains^ =
    BacklogDrains.Drains(
      backlog,
      BacklogLegal(sources, discovery, fetching, ingestQueue),
      authorizer,
      clock,
      new BacklogDrains.Failures:
        def failed(problems: Problems): Unit =
          Logger.root.error(s"ingest backlog: the drain failed: ${problems.toString}")
    )
  lazy val collections: Collections = Collections(
    sources,
    PluginCollections(plugins, Guarded(collectionCallBudget, clock, ProviderCalled.Journal.none)),
    originals,
    ingestQueue
  )
  lazy val collectionsControllers: CollectionsControllers = CollectionsControllers(collections, sources, answers)
  lazy val collectionsHandlers: CollectionsRoutes = CollectionsRoutes(collectionsControllers, authorizer)
  def coverRun(): CoverRun^ = CoverRun(
    coverCandidates,
    assets,
    sourceDisplays,
    SourcePictures(assets, openLibrary),
    illustrations,
    CalibreCover(plugins.current, pluginGuard, sources, covers, mediaTransactions),
    coverFiles,
    remoteCovers,
    illustrationRules.current,
    illustrationThumbnails
  )
  lazy val discoveryControllers: DiscoveryControllers = DiscoveryControllers(discovery, retractions)
  lazy val discoveryHandlers: DiscoveryRoutes = DiscoveryRoutes(discoveryControllers, authorizer)
  lazy val figureControllers: FigureControllers = FigureControllers(mediaReads, assets, LibraryControllers.wire)
  lazy val figureHandlers: FigureHandlers = FigureHandlers(figureControllers, figureUploads, authorizer)
  lazy val formatting: FormatControllers = FormatControllers(sources, sourceArticles, MarkdownParser.tables)
  lazy val ingestControllers: IngestControllers =
    IngestControllers(sources, originals, ingestQueue, CorpusDocuments(corpus, uploadLimit))
  lazy val ingestHandlers: IngestHandlers = DI.wire[IngestHandlers]
  def ingestPictures(): Ingest.Pictures^ = IngestPictures(
    illustrations,
    coverCandidates,
    openLibrary,
    illustrationRules,
    illustrationThumbnails,
    remoteCovers,
    authorizer
  )
  lazy val libraryAgentTools: LibraryAgentTools^ =
    LibraryAgentTools(libraryControllers, searchControllers, queryControllers, discoveryControllers, toolResultCaps)
  lazy val libraryControllers: LibraryControllers = DI.wire[LibraryControllers]
  lazy val libraryHandlers: LibraryHandlers =
    LibraryHandlers(libraryControllers, writingControllers, formatting, authorizer, pictureViews.sources)
  lazy val noteImports: NoteImportService = NoteImportService(mediaTransactions, sources, assets)
  lazy val notePublication: NotePublication = NotePublication(noteImports, figureMeasure, assetLimit)
  def noteSeed(files: Files^): NoteSeed^ =
    NoteSeed(files, NoteFiles(files, sourceNotes, figureMeasure, assetLimit), noteImports, sources)
  lazy val pages: ServerPages = ServerPages(
    sources = sourcePages,
    authentication = authentication,
    authorizer = authorizer,
    answers = answers,
    build = webBuild,
    theme = pageTheme
  )
  lazy val pictureViews: PictureViews = PictureViews(cardPictures, cardSettings, mediaTransactions)
  lazy val queryControllers: QueryControllers = DI.wire[QueryControllers]
  lazy val queryHandlers: QueryHandlers = DI.wire[QueryHandlers]
  lazy val queueControllers: QueueControllers =
    QueueControllers(
      queues,
      goals,
      AcquisitionQueueItems(worklist, authorizer),
      QueueControllers.Pages(size = searchLimits.most, most = searchLimits.most)
    )
  lazy val queueHandlers: QueueHandlers = QueueHandlers(queueControllers, authorizer)
  lazy val recheckControllers: RecheckControllers =
    RecheckControllers(rechecking, acquisitionClock, JobsControllers.info)
  lazy val recheckHandlers: RecheckRoutes = RecheckRoutes(recheckControllers, authorizer)
  lazy val rechecking: Rechecking = Rechecking(
    sources,
    worklist,
    attempts,
    fetching,
    acquiring,
    jobs,
    acquisitionClock,
    verdictSettings,
    recheckSettings,
    recheckSchedule,
    subjects
  )
  lazy val searchControllers: SearchControllers = DI.wire[SearchControllers]
  lazy val searchHandlers: SearchHandlers = DI.wire[SearchHandlers]
  lazy val seedControllers: SeedControllers =
    SeedControllers(corpus, sourceNotes, figureMeasure, assetLimit, noteImports, sources, answers)
  lazy val seedHandlers: SeedHandlers = SeedHandlers(seedControllers, authorizer)
  lazy val seedingPasses: SeedingPasses = SeedingPasses()
  lazy val sourceImages: LibraryControllers.Images = new LibraryControllers.Images:
    def absolute(citekey: WireCitekey, markdown: Markdown): Markdown =
      Markdown.lift.carried(
        FigureText.lift
          .carried(markdown)
          .absolute(
            WireAsset.Source.lift.carried(citekey),
            WireIiif.PublicUrl.lift.carried(imageSettings.current.publicUrl)
          )
      )
  lazy val sourcePages: SourcePages = SourcePages(
    sources = sources,
    findings = findings,
    citations = citations,
    prose = MarkdownHtml.tables,
    resolver = doiResolver,
    images = Some(sourceImages)
  )
  lazy val writingControllers: WritingControllers = DI.wire[WritingControllers]

object LibraryComposition:
  def verdictSettings(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[Verdict.Settings]] =
    graph
      .node[Verdict.Settings](
        Plan.Name("acquire.verdicts"),
        Vector.empty,
        Vector(Plan.Key("histmersion.acquire.recheck"))
      )(building =>
        AcquisitionConfig
          .settings(building.config.resolved)
          .map(_.verdicts)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.acquire.recheck"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def acquirePolicy(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[Acquiring.Policy]] =
    graph
      .node[Acquiring.Policy](
        Plan.Name("acquire.policy"),
        Vector.empty,
        Vector(Plan.Key("histmersion.acquire.allow-unauthorised"))
      )(building =>
        AcquirePolicyConfig
          .settings(building.config.resolved)
          .map(_.policy)
          .left
          .map(_ =>
            NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.acquire.allow-unauthorised")))
          )
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def fetchSettings(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, Live[ChainFetching.Settings]] =
    graph
      .node[ChainFetching.Settings](
        Plan.Name("acquire.chain"),
        Vector.empty,
        Vector(Plan.Key("histmersion.acquire.chain"), Plan.Key("histmersion.acquire.allow-unauthorised"))
      )(building =>
        FetchChainConfig
          .settings(building.config.resolved)
          .map(read => ChainFetching.Settings(read.order, read.unauthorised))
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.acquire.chain"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def candidateLimits(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, Live[CandidateService.Limits]] =
    graph
      .node[CandidateService.Limits](
        Plan.Name("acquire.candidate-limits"),
        Vector.empty,
        Vector(Plan.Key("histmersion.limits"))
      )(building =>
        CandidateLimitsConfig
          .settings(building.config.resolved)
          .map(_.limits)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.limits"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def recheckSettings(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[Recheck.Settings]] =
    graph
      .node[Recheck.Settings](
        Plan.Name("acquire.recheck"),
        Vector.empty,
        Vector(Plan.Key("histmersion.acquire.recheck"))
      )(building =>
        RecheckConfig
          .read(building.config.resolved)
          .map(_.settings)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.acquire.recheck"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def autoEnrichSettings(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, Live[AutoEnrich.Settings]] =
    graph
      .node[AutoEnrich.Settings](
        Plan.Name("agents.auto-enrich"),
        Vector.empty,
        Vector(Plan.Key("histmersion.agents.enabled"), Plan.Key("histmersion.agents.auto-enrich"))
      )(building =>
        AutoEnrichConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.auto-enrich"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def currencySettings(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, Live[CurrencyCheck.Settings]] =
    graph
      .node[CurrencyCheck.Settings](
        Plan.Name("agents.currency"),
        Vector.empty,
        Vector(
          Plan.Key("histmersion.agents.scheduler.currency-sources"),
          Plan.Key("histmersion.agents.scheduler.followups-per-source")
        )
      )(building =>
        CurrencyConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.scheduler"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def seedSettings(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[Seeding.Settings]] =
    graph
      .node[Seeding.Settings](
        Plan.Name("agents.seeding"),
        Vector.empty,
        Vector(
          Plan.Key("histmersion.agents.scheduler.seed-goals-per-tick"),
          Plan.Key("histmersion.agents.scheduler.seed-every-hours"),
          Plan.Key("histmersion.agents.scheduler.seed-ingest-per-goal")
        )
      )(building =>
        SeedingConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.scheduler"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def recheckSchedule(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[Recheck.Schedule]] =
    graph
      .node[Recheck.Schedule](
        Plan.Name("acquire.schedule"),
        Vector.empty,
        Vector(Plan.Key("histmersion.acquire.recheck"), Plan.Key("histmersion.agents"))
      )(building =>
        RecheckConfig
          .schedule(building.config.resolved)
          .left
          .map(_ =>
            NonEmptyVector.one(
              Setting.Problem.Malformed(Setting.Key("histmersion.acquire.recheck"))
            )
          )
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def sweepSettings(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[Sweeping.Settings]] =
    graph
      .node[Sweeping.Settings](
        Plan.Name("acquire.candidates"),
        Vector.empty,
        Vector(Plan.Key("histmersion.acquire.candidates"))
      )(building =>
        CandidateSweepConfig
          .read(building.config.resolved)
          .map(_.settings)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.acquire.candidates"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def decisionModes(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[Set[Approval.Kind]]] =
    graph
      .node[Set[Approval.Kind]](
        Plan.Name("research.decisions"),
        Vector.empty,
        Vector(Plan.Key("histmersion.agents.approvals"))
      )(building =>
        OpenWorkConfig
          .read(building.config.resolved)
          .map(_.automatic)
          .left
          .map(_ =>
            NonEmptyVector.one(
              Setting.Problem.Malformed(Setting.Key("histmersion.agents.approvals"))
            )
          )
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

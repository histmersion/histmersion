package com.histmersion
package server

import api.automation.activity.ActivityOperations
import api.automation.agents.{AgentOperations, AgentStateOperations, RunOperations}
import api.automation.approvals.ApprovalOperations
import api.automation.autopilot.AutopilotOperations
import api.automation.goals.GoalOperations
import api.automation.managers.{HintAnswer, ManagerOperations}
import api.automation.models.{ModelOperations, ProbeInfo, QuotaGuardInfo, QuotaGuardOperations}
import api.automation.scheduler.SchedulerOperations
import api.automation.worklists.QueueOperations
import api.basemap.BasemapOperations
import api.catalogue.events.EventCataloguesOperations
import api.catalogue.events.EventsOperations
import api.catalogue.evidence.EvidenceOperations
import api.catalogue.gazetteer.GazetteerOperations
import api.catalogue.maptiles.MapTilesOperations
import api.catalogue.periods.PeriodsOperations
import api.catalogue.places.PlacesOperations
import api.data.backup.BackupOperations
import api.data.checks.LintOperations
import api.data.credits.CreditOperations
import api.data.diagnostics.AboutOperations
import api.data.exchange.{BundleOperations, MergeOperations}
import api.data.maintenance.MaintenanceOperations
import api.data.mirror.MirrorOperations
import api.data.storage.StorageOperations
import api.jobs.JobsOperations
import api.kernel.{BuildId, Markdown}
import api.kernel.operation.{Catalogue, Command, Operation, Projection}
import api.kernel.time.Year
import api.library.Citekey as WireCitekey
import api.library.{LibraryOperations, SourceFiles}
import api.library.acquisition.DiscoveryOperations
import api.library.acquisition.{
  AcquireOperations,
  AcquisitionOperations,
  BacklogOperations,
  RecheckOperations,
  SweepOperations
}
import api.library.collections.CollectionsOperations
import api.library.ingest.IngestOperations
import api.library.notes.SeedOperations
import api.library.query.QueryOperations
import api.library.search.SearchOperations
import api.log.LogOperations
import api.media.assets.{Asset as WireAsset, AssetOperations, FigureText, Iiif as WireIiif, IiifOperations}
import api.media.covers.CoverOperations
import api.media.figures.FigureOperations
import api.media.imports.ImportOperations
import api.media.links.AssetLinkOperations
import api.media.pictures.PictureOperations
import api.personal.PersonalOperations
import api.plugins.PluginsOperations
import api.research.articles.ArticleOperations
import api.research.resolve.ResolveOperations
import api.settings.SettingsOperations
import api.settings.instance.{About, Info, InstanceOperations, UiConfig}
import config.automation.{
  AgentStateConfig,
  ApprovalConfig,
  AutoApprovalsConfig,
  AutopilotConfig,
  CodexRetentionConfig,
  FocusConfig,
  GenerationConfig,
  GoalPlanningConfig,
  ManagersConfig,
  ModelSettingsConfig,
  PlanConfig,
  PromptConfig,
  RunDocumentConfig,
  RunReadConfig,
  RunSupervisorConfig,
  RunTokenConfig,
  RunWatchdogConfig,
  SchedulerConfig,
  SpendingConfig,
  StepConfig,
  ToolResultCapConfig
}
import config.catalogue.EventsConfig
import config.data.StorageBudgetsConfig
import config.library.OcrConfig
import config.library.{
  AcquirePolicyConfig,
  AcquisitionConfig,
  AcquisitionWorkflowConfig,
  AutoEnrichConfig,
  CandidateLimitsConfig,
  CandidateSweepConfig,
  CurrencyConfig,
  EnrichmentConfig,
  OpenWorkConfig,
  RecheckConfig,
  SeedingConfig
}
import config.media.{
  CardConfig,
  CoverConfig,
  IiifConfig,
  IllustrationConfig,
  ImportConfig,
  LicenceConfig,
  OpenLibraryConfig
}
import config.personal.PersonalConfig
import config.plugins.{FetchChainConfig, PluginsConfig}
import config.research.{
  CompileArticleConfig,
  InferFilterConfig,
  ProposeArticlesConfig,
  ResearchConfig,
  ResearchManagersConfig,
  ReviewArticleConfig
}
import config.settings.Ui
import config.settings.{Layers, McpConfig}
import config.storage.StorageConfig
import domain.automation.activity.{ActivityControllers, ActivityHandlers, Timeline}
import domain.automation.agents.{
  AgentDefinition,
  AgentGateway,
  AgentRole,
  AgentStateControllers,
  AgentStateHandlers,
  AgentStateService,
  DurableSupervisor,
  DurableWorker,
  Engine,
  Lease,
  LentTools,
  ProbeTools,
  RunAdmission,
  RunControllers,
  RunDocuments,
  RunHandlers,
  RunOptionsParser,
  RunPrograms,
  RunRead,
  RunRetention,
  RunSelection,
  RunService,
  RunStarters,
  RunSteps,
  RunSupervisor,
  RunToken,
  RunTokens,
  RunWatchdog,
  Scratch,
  StepJournal,
  StepTokens,
  ToolResultCap
}
import domain.automation.agents.generation.{
  AgentGeneration,
  AgentHandlers,
  AgentTreeControllers,
  BundledTrees,
  Canonical,
  CanonicalFiles,
  TreeGenerator
}
import domain.automation.approvals.{
  ApprovalControllers,
  ApprovalHandlers,
  ApprovalOpening,
  ApprovalRunFacts,
  ApprovalService,
  ApprovalSettlement,
  DecisionPolicy,
  DecisionState,
  RunApprovalStore
}
import domain.automation.autopilot.{
  AutopilotControllers,
  AutopilotDrain,
  AutopilotGoals,
  AutopilotHandlers,
  AutopilotService,
  AutopilotUpkeep,
  Housekeeper
}
import domain.automation.data.MetaMirror
import domain.automation.focus.FocusService
import domain.automation.goals.{
  GoalControllers,
  GoalHandlers,
  GoalPlanEffect,
  GoalPlanning,
  GoalRecordService,
  GoalService
}
import domain.automation.managers.{
  ManagerControllers,
  ManagerService,
  ManagersHandlers,
  RaisedTasks,
  ScheduleService,
  Steering,
  Supervisor
}
import domain.automation.managers.hints.{HintApproval, HintBook, HintPlanner, HintReading, HintRecorder, HintStorage}
import domain.automation.models.{
  Admissions,
  Budgets,
  CodexRetention,
  JsonAnswer,
  ModelClients,
  ModelControllers,
  ModelHandlers,
  ModelPicker,
  ModelSettings,
  ModelStep,
  PlanRefresh,
  PluginModelClients,
  PluginPlanReader,
  ProviderControllers,
  QuotaGuardControllers,
  ReservingClients,
  Spending
}
import domain.automation.scheduler.{Pass, SchedulerControllers, SchedulerHandlers, SchedulerService}
import domain.automation.subjects.{Approval, Goal, OpenWorkService, SubjectService}
import domain.automation.workflows.{ApprovalEffect, Housework, ManagerKindDefinition, ObjectiveProgress}
import domain.automation.worklists.{QueueControllers, QueueHandlers, QueueService}
import domain.catalogue.checks.CatalogueChecks
import domain.catalogue.data.CatalogueFigures
import domain.catalogue.events.{
  CatalogueStanding,
  Event,
  EventJobs,
  EventsControllers,
  EventService,
  EventsHandlers,
  EventsJobRunner,
  GeometryCodec
}
import domain.catalogue.evidence.{AttestationService, EventLinkService, EvidenceControllers, EvidenceHandlers}
import domain.catalogue.gazetteer.{
  CatalogueJobs,
  FindingCheckService,
  Gazetteer,
  GazetteerControllers,
  GazetteerJobKinds,
  GazetteerService,
  Geocode
}
import domain.catalogue.gazetteer.handlers.GazetteerHandlers
import domain.catalogue.maptiles.{MapTilesControllers, MapTileService, MapTilesHandlers}
import domain.catalogue.periods.{PeriodoDataset, PeriodsControllers, PeriodService, PeriodsHandlers, PeriodsSources}
import domain.catalogue.places.{
  FindingPlacements,
  PlaceCheckService,
  PlacesControllers,
  PlaceScopeService,
  PlaceService,
  PlacesHandlers
}
import domain.catalogue.places.refinement.Service
import domain.kernel.contribution.PluginContribution
import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, Transactor}
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.grant.Granted
import domain.kernel.paging.Paging
import domain.kernel.principal.Principal
import domain.kernel.problem.{Outcome, Problem, Problems}
import domain.library.SourceProposalEffect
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
  ChainFetching,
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
  SweepControllers,
  Sweeping,
  SweepRoutes,
  Verdict,
  WorklistService
}
import domain.library.agents.LibraryAgentTools
import domain.library.checks.{CheckService as SourceChecks, LibraryChecks, PlacementChecks, SourcePlacesChecks}
import domain.library.citations.{Articles, CitationService}
import domain.library.collections.{Collections, CollectionsControllers, PluginCollections, Routes as CollectionsRoutes}
import domain.library.data.LibraryFigures
import domain.library.findings.FindingService
import domain.library.formatting.{FormatControllers, MarkdownParser}
import domain.library.ingest.{Controllers as IngestControllers, Handlers as IngestHandlers, Ingest, Originals, Upload}
import domain.library.ingest.{CorpusDocuments, IngestJobKinds, Worker}
import domain.library.managers.{
  BacklogControllers,
  BacklogRepair,
  BacklogRoutes,
  GoalSeeding,
  IngestBacklog,
  LibraryKinds,
  Seeding,
  WatchBacklog,
  WatchKind
}
import domain.library.notes.{NoteFiles, NoteImportService, NotePublication, SourceMirror, SourceNote}
import domain.library.page.SourcePages
import domain.library.query.QueryService
import domain.library.search.{Histogram, PostgresSourcePlacesRepository, Search, SearchService, SourcePlacesService}
import domain.library.sources.{Source, SourceService}
import domain.library.stored.OaWorkDocument
import domain.library.workflows.{
  AcquisitionSweep,
  AutoEnrich,
  AutoEnrichment,
  CurrencyCheck,
  CurrencyServices,
  CurrencyUpstream,
  EnrichSource,
  SourceObjectives,
  WorkflowStorage
}
import domain.library.workflows.acquire.BacklogLegal
import domain.media.assets.{
  Asset,
  AssetService,
  Bytes,
  CardService,
  DisplayService,
  FigureControllers,
  FigureHandlers,
  FigureUploads,
  Iiif,
  IiifControllers,
  ImageRenderer,
  LicenceCheck,
  MediaChecks,
  NewFigure,
  PictureControllers,
  PictureHandlers,
  PictureService,
  ReadService
}
import domain.media.assets.IiifControllers.Handlers as IiifHandlers
import domain.media.covers.{
  CoverCandidates,
  CoverChoice,
  CoverControllers,
  CoverFiles,
  CoverHandlers,
  CoverReports,
  CoverRun,
  CoversControllers,
  CoverService,
  OpenLibrary,
  OpenLibraryService,
  SourcePictures
}
import domain.media.figures.{FigurePick, FigureService, IllustrationService, LicenceControllers, LicenceHandlers}
import domain.media.imports.{
  ImportHandlers,
  ImportJobPresentation,
  ImportReports,
  ImportsControllers,
  ImportService,
  MediaHttp,
  MediaJobRunner,
  MediaRequests,
  MediaStore,
  PluginRenditions
}
import domain.media.links.{AssetLinkControllers as LinkControllers, AssetLinkService}
import domain.media.links.AssetLinkControllers.Handlers as LinkHandlers
import domain.personal.{
  BookmarkService,
  MarksControllers,
  MarksHandlers,
  Note,
  NoteService,
  ReadingService,
  Seen,
  SeenService
}
import domain.research.agents.ResearchAgentTools
import domain.research.articles.{
  Article,
  ArticlesControllers,
  ArticleService,
  ArticlesHandlers,
  AuditControllers,
  AuditService,
  Coverage,
  CoverageControllers,
  CoverageService,
  CritiqueService,
  DeleteControllers,
  DraftControllers,
  DraftService,
  EventCitations,
  ExportControllers,
  FormattingControllers,
  FormattingService,
  GetControllers,
  ImportControllers,
  ListControllers,
  ListingService,
  PatchControllers,
  PutControllers,
  RenameControllers,
  ResearchChecks,
  ReviewControllers,
  VersionsControllers,
  WritingService
}
import domain.research.articles.{FilterEffect, PlanEffect}
import domain.research.articles.review.{LedgerService, ReviewService}
import domain.research.articles.stored.Yaml
import domain.research.data.ResearchFigures
import domain.research.data.{NoteMirror, ResearchData}
import domain.research.stored.CompileSpecs
import domain.research.workflows.{
  ArticleFacets,
  ArticleObjectives,
  CompileArticle,
  InferFilter,
  PlannedCompiles,
  ProposeArticles,
  ReviewArticle
}
import kernel.Newtype
import kernel.boundary.markdown.MarkdownHtml
import kernel.boundary.text.Show.shown
import operations.grant.Authorizer
import operations.registry.{Admission, Gated, Handlers, Mcp, OperationReference, Registry, Tool}
import plugin.api.{Registry as PluginRegistry, UpstreamBudget}
import server.data.Contributions
import server.views.{
  AboutControllers,
  AboutHandlers,
  ArticleFilters,
  ArticleFormatWording,
  ArticlePages,
  ArticleRoutes,
  GoalLinkTitles,
  LintSubjects,
  PictureViews,
  ResolveControllers,
  ResolveHandlers
}
import util.basemap.{BasemapControllers, BasemapJobs, BasemapService}
import util.basemap.handlers.BasemapHandlers
import util.data.backup.BackupControllers
import util.data.backup.handlers.BackupHandlers
import util.data.checks.{LintControllers, LintReport, LintService}
import util.data.checks.handlers.CheckHandlers
import util.data.credits.{CreditControllers, Credits}
import util.data.credits.handlers.CreditHandlers
import util.data.diagnostics.DiagnosticsService
import util.data.exchange.BundleControllers
import util.data.exchange.{
  BundleImportControllers,
  HistoryControllers,
  ImportedBundles,
  MergeApplyJobs,
  MergeControllers,
  YamlResolution
}
import util.data.exchange.handlers.BundleHandlers
import util.data.exchange.handlers.MergeHandlers
import util.data.maintenance.{Maintenance, MaintenanceControllers, MaintenanceService, VacuumJobs}
import util.data.maintenance.handlers.MaintenanceHandlers
import util.data.mirror.{Mirror, MirrorControllers}
import util.data.mirror.handlers.MirrorHandlers
import util.data.registry.Registry as DataRegistry
import util.data.storage.{
  StorageBudgets,
  StorageCache,
  StorageControllers,
  StorageFigures,
  StorageReport,
  StorageReports
}
import util.data.storage.handlers.StorageHandlers
import util.database.PhysicalStats
import util.database.{Savepoints, Schema, SharedMemory, SharedTransactor, Writes}
import util.http.Http
import util.identity.{Origin, OriginService, PostgresOriginRepository}
import util.jobs.{Job, JobsControllers, JobService, JobsHandlers, PostgresJobRepository, RunJobs}
import util.jobs.stored.JobTable
import util.log.{LogControllers, LogHandlers}
import util.nonempty.NonEmptyVector
import util.ocr.ConverterSupervisor
import util.plugins.{FetchChain, KnownContributions, PluginsControllers, PluginSet, PluginsHandlers, ProviderCalled}
import util.plugins.guard.{Guarded, HostDownload, PluginLog}
import util.runtime.Response as StreamResponse
import util.runtime.{Graph, Hot, Live, Plan, Scope, Serial}
import util.settings.Setting
import util.settings.{
  Restarter,
  Roles,
  SettingsControllers,
  SettingsHandlers,
  SettingsService,
  SettingsSource,
  SystemRoles
}
import util.settings.instance.{InstanceControllers, InstanceHandlers, InstanceInspections}
import util.storage.{Files, Root}
import util.storage.inspection.Measurement

import com.github.plokhotnyuk.jsoniter_scala.core.writeToArray
import hearth.kindlings.di.DI
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import org.ekrich.config.ConfigFactory
import scribe.Logger
import sttp.model.Header
import sttp.shared.Identity
import sttp.tapir.AnyEndpoint
import sttp.tapir.model.ServerRequest
import sttp.tapir.server.ServerEndpoint
import sttp.tapir.server.interceptor.{RequestInterceptor, RequestResult}
import sttp.tapir.server.interceptor.RequestInterceptor.RequestResultTransform
import sttp.tapir.server.netty.NettyConfig
import sttp.tapir.server.netty.sync.NettySyncServerOptions

import java.time.{Clock, Duration}

import scala.annotation.tailrec
import scala.caps.SharedCapability

final class Composition(
    val settings: SettingsSource,
    val authentication: ServerAuthentication,
    val roles: Roles,
    val systemRoles: SystemRoles,
    val info: Info,
    val build: About.Build,
    val schema: Schema.Version,
    val jobs: JobService,
    val ui: Ui,
    val webBuild: BuildId,
    val articles: ArticleService,
    val ledgers: LedgerService,
    val subjects: SubjectService,
    val openWork: OpenWorkService,
    val decisionModes: Live[Set[Approval.Kind]],
    val bookmarks: BookmarkService,
    val notes: NoteService,
    val reading: ReadingService,
    val seen: SeenService,
    val periods: PeriodService,
    val periodsSources: PeriodsSources,
    val periodsBounds: PeriodoDataset.Bounds,
    val places: PlaceService,
    val siteTypes: Service,
    val placesLimits: PlacesControllers.Limits,
    val placeScope: PlaceScopeService,
    val mediaImportTargets: ImportCatalogue,
    val mediaImports: ImportService,
    val mediaStore: MediaStore,
    val mediaImportSettings: Live[ImportConfig],
    val mediaLicences: Live[LicenceConfig],
    val events: EventService,
    val mapTiles: Live[MapTileService],
    val eventsLimits: EventsControllers.Limits,
    val attestations: AttestationService,
    val eventLinks: EventLinkService,
    val eventJobs: EventJobs^,
    val gazetteer: GazetteerService,
    val findingPlacements: FindingPlacements,
    val gazetteerFiles: Gazetteer.Files^,
    val gazetteerLimits: GazetteerControllers.Limits,
    val gazetteerSettings: CatalogueJobs.Settings,
    val basemap: BasemapService,
    val basemapSite: BasemapService.Site,
    val credits: Credits,
    val storageReports: StorageReports,
    val storageBudgets: Live[StorageBudgets],
    val physicalStats: PhysicalStats,
    val backups: BackupWiring^,
    val bundles: BundleWiring^,
    val merges: MergeWiring^,
    val maintenance: MaintenanceWiring^,
    private val clock: Clock,
    val listLimit: Live[Paging.Size],
    val jobLimits: Job.Limits,
    val activityLimits: Timeline.Limits,
    val noteLength: Live[Note.Length],
    val mcpLimits: Live[Mcp.Limits],
    val sources: SourceService,
    val search: SearchService,
    val sourcePlaces: SourcePlacesService,
    val searchLimits: Search.Limits,
    val timeline: Histogram.Limits,
    val query: QueryService,
    val mediaReads: ReadService,
    private val mediaTransactions: SharedTransactor & Savepoints,
    val cardPictures: CardService,
    val cardSettings: Live[CardConfig],
    val assets: AssetService,
    val sourceDisplays: DisplayService,
    val figureLicences: FigureService,
    val illustrations: IllustrationService,
    val illustrationRules: Live[FigurePick.Rules],
    val illustrationThumbnails: NewFigure.Thumbnails^,
    val covers: CoverService,
    val coverCandidates: CoverCandidates,
    val coverFiles: CoverService.Files^,
    val openLibrary: OpenLibraryService,
    val openLibrarySettings: Live[OpenLibraryConfig],
    val assetLinks: AssetLinkService,
    val figureMeasure: NewFigure.Measure,
    val assetLimit: Bytes.Limit,
    val pictures: PictureService,
    val pictureLimits: PictureControllers.Limits,
    val imageSettings: Live[Iiif.Settings],
    val originals: Originals,
    val ingestQueue: Worker,
    val uploadLimit: Upload.Size,
    val corpus: Option[Root],
    val queues: QueueService,
    val goals: GoalService,
    val goalRecords: GoalRecordService,
    val agentStates: AgentStateService,
    val approvals: ApprovalService,
    val approvalProposals: ApprovalService.Proposals,
    val approvalSettings: Live[ApprovalService.Settings],
    val agentStateLimits: Live[Scratch.Limits],
    val agentGeneration: Live[AgentGeneration],
    val agentHomes: Root,
    val agentsAtStart: AgentGeneration.AtStart,
    val runTokens: RunTokens,
    val toolResultCaps: Live[ToolResultCap],
    val articleFollower: Article.Rename.Follower,
    val findings: FindingService,
    val citations: CitationService,
    val sourceArticles: Articles,
    val sourceNotes: SourceNote.Format,
    val doiResolver: Source.Doi.Resolver,
    val reloading: Reloading^,
    val restarter: Restarter,
    val plugins: Live[PluginSet],
    val pluginHttp: Http^,
    val pluginGuard: Guarded,
    val upstreamQuotas: UpstreamQuotaService,
    val coreLimits: Live[CoreQuota.Limits],
    val upstreamBudgets: UpstreamBudget.Lender,
    val worklist: WorklistService,
    val candidates: CandidateService,
    val attempts: AttemptService,
    private val acquisitionClock: Clock,
    val verdictSettings: Live[Verdict.Settings],
    val acquisitionGeneration: Live[Option[Attempt.Generation]],
    val recheckSettings: Live[Recheck.Settings],
    val recheckSchedule: Live[Recheck.Schedule],
    val sweepSettings: Live[Sweeping.Settings],
    val searching: Searching,
    val candidateLimits: Live[CandidateService.Limits],
    val research: ResearchConfig,
    val ids: IdSource,
    val origin: Id[Origin],
    val discovery: Discovery,
    val retractions: Retraction.Mirror,
    val fetching: Fetching,
    val acquirePolicy: Live[Acquiring.Policy],
    val log: ServerLog,
    val sourceChecks: SourceChecks,
    val licences: LicenceCheck,
    val findingChecks: FindingCheckService,
    val placeChecks: PlaceCheckService,
    val lintLimit: Live[LintReport.Limit],
    val converterSupervisor: ConverterSupervisor = ConverterSupervisor.none,
    val ocrParallelism: OcrConfig.Parallelism = OcrConfig.Parallelism(1),
    private val collectionCallBudget: Duration = Duration.ofSeconds(60L),
    val liveEvents: Option[Live[EventComponents]] = None,
    val modelListening: PluginModelClients.Listening = PluginModelClients.Listening.Remote,
    val modelRuntimes: Option[PluginModelClients.Runtimes^] = None,
    val modelSpending: Option[ModelSpending] = None,
    val fetchOrder: Live[Vector[PluginRegistry.Id]] = Live.fixed(Vector.empty),
    val modelAdmissions: Option[Admissions] = None,
    val runStorage: Option[RunStorage] = None,
    val managerStore: Option[ManagerService] = None,
    val scheduleStore: Option[ScheduleService] = None,
    val managersSettings: Option[ManagersConfig.Settings] = None,
    val watchSettings: Option[WatchKind.Settings] = None,
    val backlogSettings: Option[IngestBacklog.Settings] = None,
    val seedSettings: Option[Live[Seeding.Settings]] = None,
    val researchManagers: Option[ResearchManagersConfig] = None,
    val focusStore: Option[FocusService] = None,
    val schedulerStore: Option[SchedulerService.Store] = None,
    val schedulerSettings: Option[SchedulerConfig.Read] = None,
    val schedulerPoolCaps: Option[Map[Pass.Pool, Pass.Places]] = None,
    val focusSettings: Option[FocusConfig.Settings] = None,
    val autopilotStore: Option[AutopilotService] = None,
    val autopilotSettings: Option[AutopilotConfig.Settings] = None,
    val autoApprovalSettings: Option[AutoApprovalsConfig.Settings] = None,
    val autopilotUpkeep: Option[AutopilotUpkeep.Settings] = None,
    val runSupervision: Option[Live[RunSupervisor.Settings]] = None,
    val runGraph: Option[Graph[Layers, Http^{}]] = None,
    val runWatchdog: Option[Live[RunWatchdog.Settings]] = None,
    val runReading: Option[Live[RunRead.Settings]] = None,
    val currencySettings: Option[Live[CurrencyCheck.Settings]] = None,
    val goalPlanning: Option[GoalPlanningWiring.Inputs] = None,
    val autoEnrichSettings: Option[Live[AutoEnrich.Settings]] = None,
    val enrichment: Option[EnrichmentWiring.Inputs] = None,
    val acquisitionPlan: Option[AcquisitionWiring.Inputs] = None,
    val researchWorkflows: Option[ResearchWorkflowsWiring.Inputs] = None,
    val promptDirectories: Live[Canonical.Directory] = Live.fixed(Canonical.Directory(""))
) extends SharedCapability:
  private lazy val promptSource: Canonical.Source = CanonicalFiles.reader(
    promptDirectories,
    AgentDefinition.bundled.flatMap(_.tools).distinct,
    AgentRole.values.toVector
  )
  private lazy val remoteCovers: OpenLibrary.Fetch^ =
    val settings = openLibrarySettings
    val policy = new Live[MediaRequests]:
      def current: MediaRequests = settings.current.requests
    val http = new MediaHttp(pluginHttp, policy, clock, MediaHttp.waiting)
    new OpenLibrary.Fetch:
      def picture(key: CoverChoice.Key): Either[Problems, OpenLibrary.Download] =
        val config = settings.current
        CoverFiles.Remote(config.remote, config.maxBytes, http).picture(key)

  private def coverRun(): CoverRun^ = CoverRun(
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

  def acquireCover(
      source: Asset.Source,
      isbns: Vector[CoverChoice.Isbn],
      oclc: Option[CoverChoice.Oclc],
      mode: OpenLibraryService.Mode,
      creator: Creator
  )(using Granted.MediaWrite): Either[Problems, OpenLibraryService.Result] =
    openLibrary.acquire(source, isbns, oclc, mode, creator, remoteCovers)

  def acquireSourceCover(
      source: Asset.Source,
      isbns: Vector[CoverChoice.Isbn],
      oclc: Option[CoverChoice.Oclc],
      mode: OpenLibraryService.Mode,
      creator: Creator
  )(using Granted.MediaWrite): Either[Problems, SourcePictures.Result] =
    val local = CalibreCover(plugins.current, pluginGuard, sources, covers, mediaTransactions)
    SourcePictures(assets, openLibrary).cover(source, isbns, oclc, mode, creator, local, coverFiles, remoteCovers)

  def illustrate(source: Asset.Source, mode: IllustrationService.Mode, creator: Creator)(using
      Granted.MediaWrite
  ): Either[Problems, IllustrationService.Selection] =
    illustrations.choose(source, mode, illustrationRules.current, creator, illustrationThumbnails)

  private def ingestPictures(): Ingest.Pictures^ = IngestPictures(
    illustrations,
    coverCandidates,
    openLibrary,
    illustrationRules,
    illustrationThumbnails,
    remoteCovers,
    authorizer
  )

  def startWorkers()(using Scope): Either[Problems, Unit] =
    for
      _ <- recoverKinds(recoveredKinds.toList)
      count <- ingestQueue.recover(IngestAuthority(authorizer))
      _ <- recheckControllers.recover()
      _ <- startRuns()
    yield
      Logger.root.info(s"OCR recovery: $count unfinished job(s) marked failed")
      generateAgentTrees()
      log.writer.run()
      converterSupervisor.start()
      val _ = Scope.fork(backups.jobs.run())
      val _ = Scope.fork(housekeeping.run(housekeepingJobs))
      watchBacklog.foreach { backlog =>
        val _ = Scope.fork(backlogDrains.serve(backlogWork(backlog)))
      }
      seedingParts.foreach { (backlog, store, focus, settings) =>
        val _ = Scope.fork(seedingPasses.serve(seedingWork(backlog, store, focus, settings)))
      }
      val _ = Scope.fork(vacuumJobs.run())
      val _ = Scope.fork(mergeApplyJobs.run())
      val _ = Scope.fork(mediaRunner.run(problems => Logger.root.error(s"a media job failed: ${problems.toString}")))
      val pictures = ingestPictures()
      val enrichment = ingestEnrichment
      OcrConfig.Parallelism.workers(ocrParallelism).foreach { _ =>
        val _ = Scope.fork(ingestQueue.run(pictures, enrichment, IngestAuthority(authorizer)))
      }

  private def startRuns()(using Scope): Either[Problems, Unit] = runSupervisor match
    case Some(supervisor) => supervisor.start()
    case None             => Right(())

  private lazy val ingestEnrichment: Ingest.Enrichment =
    (autoEnrichSettings, runStorage, runEngine, runSupervisor, modelChoice, modelSpending) match
      case (Some(settings), Some(storage), Some(engine), Some(supervisor), Some(choice), Some(spending)) =>
        AutoEnrichment(
          sources,
          storage.runs,
          (managerStore, managersSettings.map(_.running)) match
            case (Some(store), Some(ManagersConfig.Running.On)) => ManagedEnrichment(store, managerKinds)
            case _ => RunEnrichmentDispatch(engine, supervisor, choice.selection, spending.settings),
          settings,
          answers,
          Serial()
        )
      case _ => Ingest.Enrichment.none

  def stopRuns(): Unit = runSupervisor.foreach(
    _.close().left.foreach(problems => Logger.root.error(s"run supervision could not stop: ${problems.toString}"))
  )

  private def generateAgentTrees(): Unit =
    agentTreeControllers.started(agentsAtStart).foreach {
      case Right(generated) =>
        Logger.root.info(
          s"agent runtimes generated in ${generated.dir.shown}: ${generated.files.shown} file(s), " +
            s"${generated.written.shown} changed, ${generated.removed.shown} removed"
        )
      case Left(problems) => Logger.root.warn(s"agent runtimes not generated: ${problems.toString}")
    }

  @tailrec private def recoverKinds(entries: List[Job.Kinds.Entry]): Either[Problems, Unit] = entries match
    case Nil           => Right(())
    case entry :: rest =>
      jobs.interrupted(entry.kind) match
        case Left(problems) => Left(problems)
        case Right(count)   =>
          Logger.root.info(s"${entry.kind} recovery: $count unfinished job(s) marked failed")
          recoverKinds(rest)

  def fetchChain(
      guarded: Guarded,
      sink: PluginLog.Sink,
      download: HostDownload^,
      generation: PluginSet
  ): FetchChain^{download, upstreamBudgets} =
    FetchChain(guarded, sink, download, upstreamBudgets, generation.registered.toSet)

  lazy val page: UiConfig = UiConfig(
    tiles = UiConfig.Tiles.lift.rewrapped(ui.tiles),
    tilesMaxZoom = UiConfig.Zoom.lift.rewrapped(ui.tilesMaxZoom),
    markerRadius = UiConfig.Pixels.lift.rewrapped(ui.markerRadius),
    viewportDebounceMs = UiConfig.Millis.lift.rewrapped(ui.viewportDebounceMs),
    pageSize = UiConfig.Rows.lift.rewrapped(ui.pageSize),
    facetSuggestions = UiConfig.Rows.lift.rewrapped(ui.facetSuggestions),
    placeSearchLetters = UiConfig.Letters.lift.rewrapped(ui.placeSearchLetters),
    treeDepth = UiConfig.Depth.lift.rewrapped(ui.treeDepth),
    treeSamples = UiConfig.Rows.lift.rewrapped(ui.treeSamples),
    maxBuckets = UiConfig.Limit.lift.rewrapped(ui.maxBuckets),
    debounce = UiConfig.Debounce(
      suggestMs = UiConfig.Millis.lift.rewrapped(ui.debounce.suggestMs),
      searchMs = UiConfig.Millis.lift.rewrapped(ui.debounce.searchMs),
      reloadMs = UiConfig.Millis.lift.rewrapped(ui.debounce.reloadMs),
      previewMs = UiConfig.Millis.lift.rewrapped(ui.debounce.previewMs)
    ),
    time = UiConfig.Time(
      min = Year.lift.rewrapped(ui.time.min),
      max = Year.lift.rewrapped(ui.time.max),
      defaultFrom = Year.lift.rewrapped(ui.time.defaultFrom),
      defaultTo = Year.lift.rewrapped(ui.time.defaultTo)
    ),
    narrowMaxWidthPx = UiConfig.Pixels.lift.rewrapped(ui.narrowMaxWidthPx),
    narrowMaxHeightPx = UiConfig.Pixels.lift.rewrapped(ui.narrowMaxHeightPx),
    tabletMaxWidthPx = UiConfig.Pixels.lift.rewrapped(ui.tabletMaxWidthPx),
    events = UiConfig.Events(
      localFadeSeconds = UiConfig.Interval.lift.rewrapped(ui.events.localFadeSeconds),
      regionalFadeSeconds = UiConfig.Interval.lift.rewrapped(ui.events.regionalFadeSeconds),
      mapLimit = UiConfig.Limit.lift.rewrapped(ui.events.mapLimit),
      outlineToleranceDeg = UiConfig.Degrees.lift.rewrapped(ui.events.outlineToleranceDeg)
    ),
    mapTiles = UiConfig.MapTiles(
      maxZoom = UiConfig.Zoom.lift.rewrapped(ui.mapTiles.maxZoom),
      playbackBucketSeconds = UiConfig.Interval.lift.rewrapped(ui.mapTiles.playbackBucketSeconds)
    ),
    countersPollSeconds = UiConfig.Seconds.lift.rewrapped(ui.countersPollSeconds),
    jobPollMs = UiConfig.Millis.lift.rewrapped(ui.jobPollMs),
    keyRequired = UiConfig.KeyRequired(literal = true),
    tilesTone = UiConfig.Tone.lift.rewrapped(ui.tilesTone),
    tilesMuted = UiConfig.Tiles.lift.rewrapped(ui.tilesMuted),
    docsUrl = UiConfig.Docs.lift.rewrapped(ui.docsUrl),
    doiResolver = UiConfig.DoiResolver.lift.rewrapped(ui.doiResolver),
    mapStart = UiConfig.MapStart(
      mode = UiConfig.MapStart.Mode.lift.rewrapped(ui.mapStart.mode),
      lat = UiConfig.Degrees.lift.rewrapped(ui.mapStart.lat),
      lon = UiConfig.Degrees.lift.rewrapped(ui.mapStart.lon),
      zoom = UiConfig.MapStart.Level.lift.rewrapped(ui.mapStart.zoom),
      label = UiConfig.MapStart.Label.lift.rewrapped(ui.mapStart.label)
    ),
    setupDue = UiConfig.SetupDue(literal = false),
    buildId = webBuild
  )
  lazy val policy: ServerPolicy = DI.wire[ServerPolicy]
  lazy val authorizer: Authorizer = DI.wire[Authorizer]
  lazy val answers: ServerAnswers = DI.wire[ServerAnswers]
  lazy val registry: Registry = Registry(authentication, authorizer, log.answers(answers))
  private lazy val requestAdmission: Admission = new Admission:
    def apply[A](operation: Operation.Id)(work: => Either[Problems, A]): Either[Problems, A] =
      if operation == MaintenanceOperations.operation(MaintenanceOperations.Restore).id ||
        operation == MaintenanceOperations.operation(MaintenanceOperations.Status).id
      then work
      else maintenance.admission.lease().flatMap(lease => lease(work).flatten)

  private def admitted[Op[_, _]](
      catalogue: Catalogue[Op],
      handlers: Handlers[Op]^
  )(using transport: StreamResponse.Transport): Vector[ServerEndpoint[Any, Identity]] =
    registry.rest(catalogue, Handlers.admitted(catalogue, handlers, requestAdmission), transport)
  lazy val listing: Command.Listing = Command.Listing(
    registry.commands[InstanceOperations](InstanceOperations) ++
      registry.commands[AboutOperations](AboutOperations) ++
      registry.commands[PluginsOperations](PluginsOperations) ++
      registry.commands[SettingsOperations](SettingsOperations) ++
      registry.commands[PersonalOperations](PersonalOperations) ++
      registry.commands[PeriodsOperations](PeriodsOperations) ++
      registry.commands[PlacesOperations](PlacesOperations) ++
      registry.commands[EventsOperations](EventsOperations) ++
      registry.commands[EvidenceOperations](EvidenceOperations) ++
      registry.commands[GazetteerOperations](GazetteerOperations) ++
      registry.commands[EventCataloguesOperations](EventCataloguesOperations) ++
      registry.commands[JobsOperations](JobsOperations) ++
      registry.commands[CreditOperations](CreditOperations) ++
      registry.commands[BackupOperations](BackupOperations) ++
      registry.commands[BundleOperations](BundleOperations) ++
      registry.commands[MergeOperations](MergeOperations) ++
      registry.commands[MaintenanceOperations](MaintenanceOperations) ++
      registry.commands[StorageOperations](StorageOperations) ++
      registry.commands[MirrorOperations](MirrorOperations) ++
      registry.commands[LintOperations](LintOperations) ++
      registry.commands[SeedOperations](SeedOperations) ++
      registry.commands[QueueOperations](QueueOperations) ++
      registry.commands[GoalOperations](GoalOperations) ++
      registry.commands[AgentStateOperations](AgentStateOperations) ++
      registry.commands[RunOperations](RunOperations) ++
      registry.commands[ManagerOperations](ManagerOperations) ++
      registry.commands[SchedulerOperations](SchedulerOperations) ++
      registry.commands[AutopilotOperations](AutopilotOperations) ++
      registry.commands[ApprovalOperations](ApprovalOperations) ++
      registry.commands[ActivityOperations](ActivityOperations) ++
      registry.commands[AgentOperations](AgentOperations) ++
      registry.commands[ModelOperations](ModelOperations) ++
      registry.commands[LibraryOperations](
        SourceFiles(Projection.Note.Size.lift.carried(assetLimit))
      ) ++
      registry.commands[IngestOperations](IngestOperations) ++
      registry.commands[SearchOperations](SearchOperations) ++
      registry.commands[QueryOperations](QueryOperations) ++
      registry.commands[PictureOperations](PictureOperations) ++
      registry.commands[AssetOperations](AssetOperations) ++
      registry.commands[FigureOperations](FigureOperations) ++
      registry.commands[CoverOperations](CoverOperations) ++
      registry.commands[ImportOperations](ImportOperations) ++
      registry.commands[AssetLinkOperations](AssetLinkOperations) ++
      registry.commands[ArticleOperations](ArticleOperations) ++
      registry.commands[ResolveOperations](ResolveOperations) ++
      registry.commands[AcquisitionOperations](AcquisitionOperations) ++
      registry.commands[RecheckOperations](RecheckOperations) ++
      registry.commands[BacklogOperations](BacklogOperations) ++
      registry.commands[SweepOperations](SweepOperations) ++
      registry.commands[DiscoveryOperations](DiscoveryOperations) ++
      registry.commands[AcquireOperations](AcquireOperations) ++
      registry.commands[CollectionsOperations](CollectionsOperations) ++
      registry.commands[BasemapOperations](BasemapOperations) ++
      registry.commands[LogOperations](LogOperations)
  )
  lazy val requirements: Operation.Requirements = Operation.Requirements(
    InstanceOperations.requirements ++ AboutOperations.requirements ++ PluginsOperations.requirements ++ SettingsOperations.requirements ++ PersonalOperations.requirements ++
      PeriodsOperations.requirements ++
      PlacesOperations.requirements ++
      EventsOperations.requirements ++
      MapTilesOperations.requirements ++
      EvidenceOperations.requirements ++
      GazetteerOperations.requirements ++
      EventCataloguesOperations.requirements ++
      JobsOperations.requirements ++
      CreditOperations.requirements ++
      BackupOperations.requirements ++
      BundleOperations.requirements ++
      MergeOperations.requirements ++
      MaintenanceOperations.requirements ++
      StorageOperations.requirements ++
      MirrorOperations.requirements ++
      LintOperations.requirements ++
      SeedOperations.requirements ++
      QueueOperations.requirements ++
      GoalOperations.requirements ++
      AgentStateOperations.requirements ++
      RunOperations.requirements ++
      ManagerOperations.requirements ++
      SchedulerOperations.requirements ++
      AutopilotOperations.requirements ++
      ApprovalOperations.requirements ++
      ActivityOperations.requirements ++
      AgentOperations.requirements ++
      ModelOperations.requirements ++
      QuotaGuardOperations.requirements ++
      LibraryOperations.requirements ++ IngestOperations.requirements ++
      SearchOperations.requirements ++
      QueryOperations.requirements ++
      PictureOperations.requirements ++
      AssetOperations.requirements ++
      FigureOperations.requirements ++
      CoverOperations.requirements ++
      ImportOperations.requirements ++
      IiifOperations.requirements ++
      AssetLinkOperations.requirements ++
      ArticleOperations.requirements ++
      ResolveOperations.requirements ++
      AcquisitionOperations.requirements ++
      RecheckOperations.requirements ++
      BacklogOperations.requirements ++
      SweepOperations.requirements ++
      DiscoveryOperations.requirements ++
      AcquireOperations.requirements ++
      CollectionsOperations.requirements ++
      BasemapOperations.requirements ++
      LogOperations.requirements
  )
  lazy val contributions: PluginContribution.Directory = contribution =>
    plugins.current.directory(KnownContributions.firstParty).standing(contribution)
  lazy val pluginsControllers: PluginsControllers = PluginsControllers(
    plugins,
    answers,
    new PluginsControllers.Named:
      def fetchChain: Vector[PluginRegistry.Id] = fetchOrder.current
      def modelProviders: Either[Problems, Vector[PluginRegistry.Id]] = modelSpending match
        case None           => Right(Vector.empty)
        case Some(spending) =>
          spending.saved.saved.map { saved =>
            AgentRole.values.toVector
              .flatMap(role => saved.chain(role, spending.defaults.current).value.toOption.toVector)
              .flatMap(_.models)
              .map(_.provider)
              .distinct
              .map(provider => PluginRegistry.Id.lift.carried(provider))
          }
  )
  lazy val pluginsHandlers: PluginsHandlers = PluginsHandlers(pluginsControllers, authorizer)
  lazy val settingsService: SettingsService = SettingsService(settings, reloading, restarter)
  lazy val settingsControllers: SettingsControllers = SettingsControllers(settingsService, answers)
  lazy val settingsHandlers: SettingsHandlers = SettingsHandlers(settingsControllers, authorizer)
  lazy val acquisitionAbout: AcquisitionAbout =
    AcquisitionAbout(rechecking, upstreamQuotas, coreLimits, recheckSettings, recheckSchedule, verdictSettings)
  lazy val inspections: InstanceInspections = new InstanceInspections:
    def read: Either[Problems, About.Inspections] = authorizer
      .lend(operations.grant.Grant.LibraryRead, domain.kernel.principal.Principal.Local)(acquisitionAbout.inspect())
      .flatten
  lazy val instanceControllers: InstanceControllers = InstanceControllers(
    info,
    build,
    schema,
    authorizer,
    jobs,
    settings,
    page,
    listing,
    requirements,
    inspections,
    log.periodic
  )
  lazy val instanceHandlers: InstanceHandlers = DI.wire[InstanceHandlers]
  lazy val aboutControllers: AboutControllers^ = AboutControllers(
    instanceControllers,
    diagnostics,
    storageControllers,
    AgentLeaseReading(runStorage.map(_.leases), runOwners, clock)
  )
  lazy val aboutHandlers: AboutHandlers^ = AboutHandlers(aboutControllers, authorizer)
  lazy val articlesControllers: ArticlesControllers = ArticlesControllers(articles, sources)
  lazy val coverage: CoverageService =
    CoverageService(CoverageService.Site(articles, sources, search, citations, research.coverageSources))
  lazy val coverageControllers: CoverageControllers = CoverageControllers(articles, coverage, coverageNearby)
  private lazy val coverageNearby: Coverage.Nearby =
    val controllers = eventControllers
    new Coverage.Nearby:
      def events(asked: Event.Lead.Nearby.Asked): Either[Problems, Vector[Event.Lead.Nearby]] =
        controllers.current.nearby(asked)
  lazy val articleFormatting: FormattingService =
    FormattingService(FormattingService.Site(articles, sources, MarkdownParser.tables, clock))
  lazy val articleFormattingControllers: FormattingControllers =
    FormattingControllers(articles, articleFormatting, ArticleFormatWording())
  lazy val articleWriting: WritingService =
    WritingService(
      WritingService.Site(
        articles = articles,
        sources = sources,
        citations = citations,
        formatting = articleFormatting,
        reasons = research.coverageReasonChars,
        ids = ids,
        origin = origin,
        clock = clock,
        follower = articleFollower
      )
    )
  lazy val putControllers: PutControllers =
    PutControllers(articlesControllers, articleWriting, articleFormattingControllers, coverage, coverageNearby)
  lazy val patchControllers: PatchControllers = PatchControllers(articlesControllers, articleWriting, putControllers)
  lazy val versionsControllers: VersionsControllers = VersionsControllers(articles, research.articleVersions)
  lazy val articleExports: ExportControllers = researchData.renderer
  lazy val articleImports: ImportControllers = ImportControllers(articles, articleWriting, Yaml())
  lazy val renameControllers: RenameControllers = RenameControllers(articleWriting)
  lazy val deleteControllers: DeleteControllers = DeleteControllers(articleWriting)
  lazy val reviews: ReviewService = ReviewService(ReviewService.Site(articles, ledgers, subjects))
  lazy val reviewControllers: ReviewControllers = ReviewControllers(reviews)
  lazy val drafts: DraftService = DraftService(DraftService.Site(articles, sources, articleFormatting))
  lazy val draftControllers: DraftControllers = DraftControllers(drafts, ArticleFormatWording())
  lazy val audits: AuditService = AuditService(
    AuditService.Site(articles, sources, citations, MarkdownParser.tables, research.articleSummaryChars, clock)
  )
  lazy val researchData: ResearchData = ResearchData(articles, audits, coverage, Yaml(), ArticleFormatWording())
  lazy val auditControllers: AuditControllers = researchData.checks
  lazy val listings: ListingService = ListingService(ListingService.Site(articles, search, subjects))
  lazy val listControllers: ListControllers =
    ListControllers(listings, reviews, ArticleFilters(), searchLimits)
  lazy val getControllers: GetControllers = GetControllers(articlesControllers, putControllers)
  lazy val articleHandlers: ArticlesHandlers = DI.wire[ArticlesHandlers]
  lazy val resolveControllers: ResolveControllers = ResolveControllers(sources, articles)
  lazy val resolveHandlers: ResolveHandlers = DI.wire[ResolveHandlers]
  lazy val boardTallies: Seen.Tallies = BoardTallies(queues, approvals, goals)
  lazy val marksControllers: MarksControllers = DI.wire[MarksControllers]
  lazy val marksHandlers: MarksHandlers = DI.wire[MarksHandlers]
  lazy val periodsControllers: PeriodsControllers = PeriodsControllers(periods, periodsSources, periodsBounds)
  lazy val periodsHandlers: PeriodsHandlers = PeriodsHandlers(periodsControllers, authorizer)
  lazy val placesControllers: PlacesControllers = new PlacesControllers(places, placesLimits, refinement)
  lazy val refinement: RefineSites =
    new RefineSites(plugins, pluginGuard, pluginHttp, siteTypes, jobs, gazetteerSettings.batch)
  lazy val pictureViews: PictureViews = PictureViews(cardPictures, cardSettings, mediaTransactions)
  lazy val placesHandlers: PlacesHandlers = PlacesHandlers(placesControllers, authorizer, pictureViews.places)
  lazy val eventsRunner: EventsJobRunner = new EventsJobRunner(jobs, eventJobs, answers)
  lazy val eventWrites: EventsControllers.Writes = EventsControllers.Writes(eventJobs, eventsRunner)
  private lazy val eventControllers: Live[EventsControllers] =
    val running = liveEvents
    val scope = placeScope
    val standing = CatalogueStanding(contributions, jobs, RegisteredCatalogues.described(plugins, pluginGuard))
    val citing = EventCitations(articles)
    val fixed = EventsControllers(events, scope, eventsLimits, GeometryCodec(), standing, citing)
    new Live[EventsControllers]:
      def current: EventsControllers = running match
        case Some(live) => live.current.controllers(scope, standing, citing)
        case None       => fixed
  def eventsControllers: EventsControllers = eventControllers.current

  private lazy val mapTilesControllers: Live[MapTilesControllers] =
    val services = mapTiles
    val queries = eventControllers
    new Live[MapTilesControllers]:
      def current: MapTilesControllers = MapTilesControllers(services.current, queries.current)

  private lazy val mapTilesHandlers: MapTilesHandlers = MapTilesHandlers(mapTilesControllers, authorizer)
  private lazy val eventRendering: Tool.Rendering[EventsOperations] =
    val controllers = eventControllers
    new Tool.Rendering[EventsOperations]:
      def markdown[I, O](declared: EventsOperations[I, O], asked: I, answer: O) =
        Some(controllers.current.markdown(declared, asked, answer))
  lazy val eventsHandlers: EventsHandlers =
    EventsHandlers(eventControllers, eventWrites, authorizer, pictureViews.events)
  lazy val evidenceControllers: EvidenceControllers =
    EvidenceControllers(attestations, eventLinks, eventControllers, eventsLimits)
  lazy val evidenceHandlers: EvidenceHandlers = EvidenceHandlers(evidenceControllers, authorizer)
  lazy val mediaRunner: MediaJobRunner^ =
    MediaJobRunner(jobs, ImportJobPresentation(), answers, maintenance.admission)
  lazy val registeredMedia: RegisteredMedia^ =
    val settings = mediaImportSettings
    val licences = mediaLicences
    val requests = new Live[MediaRequests]:
      def current: MediaRequests = settings.current.requests
    RegisteredMedia(
      plugins,
      PluginsConfig.of(ConfigFactory.empty, Map.empty),
      getClass.getClassLoader,
      pluginGuard,
      pluginHttp,
      clock,
      mediaStore,
      provider => Right(licences.current.licences(provider)),
      PluginRenditions.Limit.lift.carried(settings.current.maxBytes),
      requests,
      MediaHttp.waiting,
      illustrationThumbnails
    )
  lazy val importsControllers: ImportsControllers^ =
    val settings = mediaImportSettings.current
    ImportsControllers(
      registeredMedia,
      mediaImports,
      mediaImportTargets,
      mediaRunner,
      new ImportReports(answers, ImportReports.Samples.lift.carried(settings.samples)),
      ImportsControllers
        .Limits(defaultLimit = settings.defaultLimit, maxLimit = settings.maxLimit, batch = settings.importBatch),
      JobsControllers.info,
      contributions
    )
  lazy val importHandlers: ImportHandlers^ = ImportHandlers(importsControllers, authorizer)
  lazy val jobKinds: Job.Kinds[?]^ =
    new Job.Kinds(
      Vector(
        basemapRunner,
        vacuumJobs,
        mergeApplyJobs,
        mediaRunner.control,
        mediaRunner.coverControl,
        runner.control,
        rechecking.control
      ) ++ eventsRunner.controls,
      Vector(
        IngestJobKinds.Ingest,
        IngestJobKinds.Reocr,
        JobTable.registeredRuns,
        GazetteerJobKinds.PlacesFetch,
        GazetteerJobKinds.PlacesHierarchy,
        GazetteerJobKinds.SiteTypes
      )
    )
  private def recoveredKinds: Vector[Job.Kinds.Entry] = jobKinds.controlled
  lazy val jobsControllers: JobsControllers^ = new JobsControllers(jobs, jobKinds, jobLimits)
  lazy val jobsHandlers: JobsHandlers^ = new JobsHandlers(jobsControllers, authorizer)
  lazy val creditControllers: CreditControllers = DI.wire[CreditControllers]
  lazy val creditHandlers: CreditHandlers = DI.wire[CreditHandlers]
  lazy val backupControllers: BackupControllers =
    BackupControllers(backups.service, backups.jobs, backups.settings, clock, answers)
  lazy val backupHandlers: BackupHandlers = BackupHandlers(backupControllers, authorizer, backups.chunks)
  lazy val bundleControllers: BundleControllers =
    BundleControllers(bundles.service, bundles.origins, answers, bundles.permit)
  lazy val bundleHandlers: BundleHandlers =
    BundleHandlers(bundleControllers, authorizer, backups.chunks, importControllers)
  lazy val mergeControllers: MergeControllers =
    MergeControllers(
      bundles.service,
      bundles.planning.service,
      merges.sessions,
      YamlResolution(),
      bundles.planning.settings,
      answers
    )
  lazy val historyControllers: HistoryControllers = HistoryControllers(merges.history, merges.settings, answers)
  lazy val importControllers: BundleImportControllers =
    BundleImportControllers(
      ImportedBundles.backedUp(bundles.imports, backups.beforeMerge),
      bundles.service,
      mergeControllers,
      bundles.planning.settings,
      answers
    )
  lazy val mergeHandlers: MergeHandlers =
    MergeHandlers(mergeControllers, historyControllers, authorizer, importControllers, mergeApplyJobs)
  lazy val mergeApplyJobs: MergeApplyJobs = MergeApplyJobs(
    merges.runs,
    bundles.applying.service(backups.beforeMerge),
    bundles.service,
    mergeControllers,
    bundles.planning.settings,
    merges.waitForRequest,
    authorizer,
    maintenance.admission,
    answers,
    clock,
    JobsControllers.info
  )
  lazy val maintenanceService: MaintenanceService = maintenance.service(
    new Maintenance.Owners:
      def guarded(using ReadTx): Either[Problems, Maintenance.Rows] = sources.guarded
      def reindex(slice: Maintenance.Slice, creator: Creator)(using
          Granted.SettingsWrite
      ): Either[Problems, Maintenance.Reindexed] =
        sources.reindexed(slice, maintenance.budget.current, creator)
    ,
    maintenanceRecovery,
    runSupervisor
  )
  lazy val maintenanceRecovery: Maintenance.Recovery =
    new Maintenance.Recovery:
      def invalidate()(using quiet: Writes.Quiet): Vector[Problems] =
        modelSpending.foreach(_ => admissions.invalidate())
        storageCache.invalidate()
        Vector(runner.restored(), refinement.restored(), basemapRunner.restored(), rechecking.restored())
          .flatMap(_.left.toOption)
      def reconcile(transactor: Transactor, creator: Creator)(using
          granted: Granted.SettingsWrite,
          quiet: Writes.Quiet
      ): Vector[Problems] =
        val _ = creator
        val restored = JobService(transactor, PostgresJobRepository(), clock, ids)
        val placed = SourcePlacesService(transactor, PostgresSourcePlacesRepository()).restored.left.toOption.toVector
        val origins = OriginService(transactor, PostgresOriginRepository()).here() match
          case Left(problems) => Vector(problems)
          case Right(here)    =>
            Vector(
              sources.restored(here.id),
              bookmarks.restored(here.id),
              notes.restored(here.id),
              reading.restored(here.id),
              articleWriting.restored(here.id)
            ).flatMap(_.left.toOption)
        val kinds = Vector(
          Job.Kind("ingest"),
          Job.Kind("reocr"),
          Job.Kind("init"),
          Job.Kind("places-hierarchy"),
          Job.Kind("site-types"),
          Job.Kind("acquire_recheck"),
          Job.Kind("places-fetch"),
          Job.Kind("events-import"),
          Job.Kind("events-candidates"),
          Job.Kind("events-rederive"),
          Job.Kind("media-import"),
          Job.Kind("media-covers"),
          Job.Kind("merge-apply")
        ) ++ recoveredKinds.map(_.kind)
        val spending = modelSpending.toVector.flatMap(_.restored(admissions, transactor).left.toOption)
        placed ++ origins ++ spending ++ kinds.distinct.flatMap(kind => restored.interrupted(kind).left.toOption)
  lazy val vacuumJobs: VacuumJobs = VacuumJobs(maintenanceService, jobs, maintenance.admission, answers)
  lazy val maintenanceControllers: MaintenanceControllers =
    MaintenanceControllers(
      maintenanceService,
      vacuumJobs,
      backups.settings,
      maintenance.settings,
      answers,
      JobsControllers.info
    )
  lazy val maintenanceHandlers: MaintenanceHandlers = MaintenanceHandlers(maintenanceControllers, authorizer)
  lazy val diagnostics: DiagnosticsService = DiagnosticsService(
    Composition.dataRegistry,
    Vector(CatalogueFigures(events, places, periods), LibraryFigures(sources), ResearchFigures(articles)),
    physicalStats
  ).fold(problems => throw Problem.Raised(problems), identity)
  lazy val storageCache: StorageCache[StorageReport] = StorageCache(
    new Live[StorageCache.Settings]:
      def current: StorageCache.Settings = storageBudgets.current.cache
    ,
    clock
  )
  lazy val storageControllers: StorageControllers^ = StorageControllers(
    StorageFigures(
      storageReports,
      diagnostics,
      backups.service,
      new Live[StorageFigures.Settings]:
        def current: StorageFigures.Settings =
          StorageFigures.Settings(tables = storageBudgets.current.tables, keep = backups.settings.current.keep)
      ,
      clock
    ),
    storageCache,
    storageBudgets,
    backups.settings
  )
  lazy val storageHandlers: StorageHandlers^ = DI.wire[StorageHandlers]
  lazy val mirror: Mirror = Mirror(
    Composition.dataRegistry.mirror.map(_._2) :+ MetaMirror.files,
    Vector(
      SourceMirror(sources, libraryControllers),
      NoteMirror(articles, articleExports),
      MetaMirror(queues, goalControllers)
    )
  )
  lazy val goalControllers: GoalControllers = GoalControllers(
    goals,
    goalRecords,
    queues,
    GoalLinkTitles(sources, articles),
    GoalControllers.Limits(
      page = GoalControllers.Limits.Size.lift.carried(searchLimits.page),
      most = GoalControllers.Limits.Size.lift.carried(searchLimits.most)
    )
  )
  lazy val goalHandlers: GoalHandlers = GoalHandlers(goalControllers, authorizer)
  lazy val agentStateControllers: AgentStateControllers = AgentStateControllers(agentStates, agentStateLimits)
  lazy val agentStateHandlers: AgentStateHandlers = AgentStateHandlers(agentStateControllers, authorizer)
  lazy val runControllers: Option[RunControllers] =
    (runStorage, runEngine, runSupervisor, modelSpending, runReading) match
      case (Some(storage), Some(engine), Some(supervisor), Some(spending), Some(reading)) =>
        Some(
          RunControllers(
            storage.runs,
            storage.journal,
            engine,
            supervisor,
            new RunControllers.Defaults:
              def defaults(pipeline: RunJobs.Pipeline): Either[Problems, Budgets.PerRun] =
                spending.spending.map(_.budgets.run)
            ,
            agentStateLimits,
            reading,
            clock,
            ResearchWorkflowsWiring.comparisons
          )
        )
      case _ => None
  lazy val runHandlers: Handlers[RunOperations] = RunHandlers(runControllers, authorizer)
  lazy val approvalEffects: Vector[ApprovalEffect.Transactional] =
    Vector(
      SourceProposalEffect(
        ApprovalEffect.Subject("status-change"),
        approvalProposals,
        sources,
        authorizer
      ),
      SourceProposalEffect(
        ApprovalEffect.Subject("edge"),
        approvalProposals,
        sources,
        authorizer
      ),
      FilterEffect(approvalProposals, articles, articleWriting, authorizer),
      PlanEffect(approvalProposals),
      GoalPlanEffect(approvalProposals)
    ) ++ hintBook.map(HintApproval(_)).toVector
  lazy val managerDecisions: Supervisor.Approvals = new Supervisor.Approvals:
    def decided(id: Approval.Id): Either[Problems, ManagerKindDefinition.Decided] =
      approvals
        .found(id)
        .map(record =>
          record.state match
            case DecisionState.Open     => ManagerKindDefinition.Decided.Open
            case DecisionState.Approved => ManagerKindDefinition.Decided.Approved
            case DecisionState.Rejected => ManagerKindDefinition.Decided.Rejected
            case DecisionState.Failed   => ManagerKindDefinition.Decided.Failed
        )
  lazy val managerControllers: Option[ManagerControllers] =
    (managerStore, scheduleStore, hintBook, managersSettings) match
      case (Some(store), Some(schedules), Some(book), Some(settings)) =>
        Some(
          ManagerControllers(
            store,
            Steering(
              store,
              managerKinds,
              runControllers.fold(Steering.Runs.none)(ManagerControllers.EngineRuns(_)),
              managerDecisions,
              mediaTransactions,
              clock
            ),
            book,
            schedules,
            goalControllers,
            runControllers,
            mediaTransactions,
            ManagerControllers.Limits(
              page = Steering.Count.lift.carried(searchLimits.page),
              most = Steering.Count.lift.carried(searchLimits.most),
              least = settings.minInterval
            )
          )
        )
      case _ => None
  lazy val managerHandlers: ManagersHandlers = ManagersHandlers(managerControllers, authorizer)
  lazy val schedulerControllers: Option[SchedulerControllers] =
    (scheduler.toOption.flatten, focusStore, focusSettings) match
      case (Some(passes), Some(focus), Some(settings)) =>
        Some(
          SchedulerControllers(
            passes,
            focus,
            FocusFacts(goals, agentRegistry.contributions.objectives),
            managerKinds.flatMap(_.items).map(_.job).distinctBy(_.wire),
            SchedulerControllers.Settings(
              max = settings.max,
              queueShown = settings.queueShown,
              stallDays = settings.stallDays,
              minSources = settings.minSources
            )
          )
        )
      case _ => None
  lazy val schedulerHandlers: SchedulerHandlers = SchedulerHandlers(schedulerControllers, authorizer)
  lazy val hintBook: Option[HintBook] = managerStore.map(store =>
    HintBook(store, approvals, managerKinds, ArticleFacets(articles, goals), HintStorage.approvals, mediaTransactions)
  )
  lazy val approvalPolicy: Live[DecisionPolicy] = new Live[DecisionPolicy]:
    def current: DecisionPolicy = DecisionPolicy(
      automatic = decisionModes.current,
      held = Set.empty,
      authority = Set.empty,
      autoWait = approvalSettings.current.autoWait
    )
  lazy val runApprovals: RunApprovalStore = RunApprovalStore(
    approvals,
    Some(
      ApprovalOpening(
        approvals,
        ApprovalSettlement(approvalProposals, approvalEffects, log.answers(answers)),
        authorizer,
        approvalPolicy
      )
    )
  )
  lazy val approvalControllers: ApprovalControllers = ApprovalControllers(
    approvals,
    approvalProposals,
    runStorage.fold(ApprovalService.Runs.unavailable)(storage => ApprovalRunFacts(storage.runs)),
    approvalEffects,
    approvalPolicy,
    new Live[ApprovalService.Limits]:
      def current: ApprovalService.Limits = approvalSettings.current.limits
    ,
    log.answers(answers),
    clock
  )
  lazy val approvalHandlers: ApprovalHandlers = ApprovalHandlers(approvalControllers, authorizer)
  lazy val activityControllers: ActivityControllers =
    ActivityControllers(jobs, runStorage.map(_.runs), queues, approvals, activityLimits, clock)
  lazy val activityHandlers: ActivityHandlers = ActivityHandlers(activityControllers, authorizer)
  lazy val queueControllers: QueueControllers =
    QueueControllers(
      queues,
      goals,
      AcquisitionQueueItems(worklist, authorizer),
      QueueControllers.Pages(size = searchLimits.most, most = searchLimits.most)
    )
  lazy val queueHandlers: QueueHandlers = QueueHandlers(queueControllers, authorizer)
  lazy val mirrorControllers: MirrorControllers = MirrorControllers(mirror)
  lazy val mirrorHandlers: MirrorHandlers = MirrorHandlers(mirrorControllers, authorizer)
  lazy val lintService: LintService = LintService(
    Composition.dataRegistry,
    Vector(
      CatalogueChecks(events, placeChecks),
      MediaChecks(licences),
      LibraryChecks(sourceChecks, PlacementChecks(findingChecks), SourcePlacesChecks(sourcePlaces)),
      ResearchChecks(auditControllers)
    )
  ).fold(problems => throw Problem.Raised(problems), identity)
  lazy val lintControllers: LintControllers = LintControllers(lintService, lintLimit)
  lazy val lintHandlers: CheckHandlers =
    CheckHandlers(lintControllers, LintSubjects(formatting, articleFormattingControllers, authorizer), authorizer)
  lazy val seedControllers: SeedControllers =
    SeedControllers(corpus, sourceNotes, figureMeasure, assetLimit, noteImports, sources, answers)
  lazy val seedHandlers: SeedHandlers = SeedHandlers(seedControllers, authorizer)
  lazy val runner: CatalogueJobs = new CatalogueJobs(
    jobs = jobs,
    gazetteer = gazetteer,
    files = gazetteerFiles,
    periods = periods,
    periodSources = periodsSources,
    bounds = periodsBounds,
    clock = clock,
    settings = gazetteerSettings,
    contributions = registeredGazetteers
  )
  lazy val registeredGazetteers: RegisteredGazetteers =
    RegisteredGazetteers(plugins, pluginGuard, pluginHttp, gazetteer, gazetteerSettings.batch)
  lazy val eventCatalogues: EventCataloguesHandlers = EventCataloguesHandlers(eventControllers, authorizer)
  lazy val admissions: Admissions = modelAdmissions.getOrElse(Admissions.of(Vector.empty, Vector.empty))
  lazy val managerKinds: Vector[ManagerKindDefinition] = libraryManagerKinds ++ researchManagerKinds
  lazy val libraryManagerKinds: Vector[ManagerKindDefinition] =
    val ports = libraryKindPorts(watchBacklog)
    LibraryKinds(ports, ports, ports, RunOptionsParser).kinds(watchSettings.map(Live.fixed))
  private def libraryKindPorts(parking: Option[WatchBacklog]): LibraryKindPorts =
    LibraryKindPorts(sources, articles, subjects, runStorage.map(_.runs), managerStore, recheckSchedule, parking)
  lazy val watchBacklog: Option[WatchBacklog] = (managerStore, backlogSettings) match
    case (Some(store), Some(settings)) =>
      Some(
        WatchBacklog(
          store,
          sources,
          worklist,
          attempts,
          goalRecords,
          queues,
          OaWorkDocument,
          libraryKindPorts(None),
          Live.fixed(settings),
          recheckSettings,
          clock
        )
      )
    case _ => None
  lazy val backlogControllers: Option[BacklogControllers] =
    (watchBacklog, managerStore, runStorage) match
      case (Some(backlog), Some(store), Some(storage)) =>
        Some(
          BacklogControllers(
            BacklogRepair(backlog, store, storage.runs, worklist, candidates, sources, goalRecords, queues, clock)
          )
        )
      case _ => None
  lazy val backlogHandlers: BacklogRoutes = BacklogRoutes(backlogControllers, authorizer)
  lazy val backlogDrains: BacklogDrains = BacklogDrains()
  private def backlogWork(backlog: WatchBacklog): BacklogDrains.Drains^ =
    BacklogDrains.Drains(
      backlog,
      BacklogLegal(sources, discovery, fetching, ingestQueue),
      authorizer,
      clock,
      new BacklogDrains.Failures:
        def failed(problems: Problems): Unit =
          Logger.root.error(s"ingest backlog: the drain failed: ${problems.toString}")
    )
  private lazy val seedingParts: Option[(WatchBacklog, ManagerService, FocusService, Live[Seeding.Settings])] =
    (watchBacklog, managerStore, focusStore, seedSettings) match
      case (Some(backlog), Some(store), Some(focus), Some(settings)) => Some((backlog, store, focus, settings))
      case _                                                         => None
  lazy val seedingPasses: SeedingPasses = SeedingPasses()
  private def seedingWork(
      backlog: WatchBacklog,
      store: ManagerService,
      focus: FocusService,
      settings: Live[Seeding.Settings]
  ): SeedingPasses.Seeds^ =
    SeedingPasses.Seeds(
      GoalSeeding(goals, focus, store, candidates, sweeping, backlog, queues, settings, clock),
      authorizer,
      new SeedingPasses.Failures:
        def failed(problems: Problems): Unit =
          Logger.root.error(s"seed before the plan: the pass failed: ${problems.toString}")
        def unswept(goal: Goal.Slug, problems: Problems): Unit =
          Logger.root.info(s"seed before the plan: goal ${goal.shown} not swept: ${problems.toString}")
    )
  lazy val researchManagerKinds: Vector[ManagerKindDefinition] = (runStorage, researchManagers) match
    case (Some(storage), Some(settings)) =>
      ResearchWorkflowsWiring.managerKinds(
        articles,
        ledgers,
        coverage,
        goals,
        approvals,
        approvalProposals,
        storage.journal,
        settings
      )
    case _ => Vector.empty

  lazy val housekeeping: Housekeeping = Housekeeping(
    Live.fixed(
      autopilotSettings.fold(Housekeeping.Every.never)(settings =>
        Housekeeping.Every(backup = settings.backupHours, lint = settings.lintHours)
      )
    )
  )
  lazy val housekeepingJobs: Housekeeping.Jobs^ =
    Housekeeping.Jobs(
      backups.jobs,
      backups.settings,
      lintService,
      authorizer,
      queues,
      clock,
      new Housekeeping.Failures:
        def unrecorded(chore: Housekeeping.Chore, problems: Problems): Unit =
          Logger.root.error(
            s"housekeeping: the worklog line of ${chore.toString} was not written: ${problems.toString}"
          )
    )
  lazy val autopilotWork: Vector[Housework] =
    (autoApprovalSettings, focusStore, runStorage, managerStore) match
      case (Some(settings), Some(focus), Some(storage), Some(store)) =>
        AutopilotWiring(
          mediaTransactions,
          approvals,
          approvalProposals,
          ApprovalSettlement(approvalProposals, approvalEffects, log.answers(answers)),
          approvalControllers,
          goals,
          focus,
          storage,
          store,
          queues,
          articles,
          search,
          authorizer,
          Live.fixed(settings),
          clock
        ).entries ++ autopilotStore.map(DrainSettling(_, storage.runs)).toVector ++ autopilotUpkeepWork.toVector
      case _ => Vector.empty
  lazy val autopilotUpkeepWork: Option[AutopilotUpkeep] =
    (autopilotStore, autopilotUpkeep, managerStore) match
      case (Some(autopilot), Some(upkeep), Some(store)) =>
        Some(AutopilotUpkeep(store, goals, goalRecords, goalObjectives, autopilot, Live.fixed(upkeep)))
      case _ => None
  lazy val autopilotControllers: Option[AutopilotControllers] =
    (autopilotStore, autoApprovalSettings, focusStore, managerStore) match
      case (Some(autopilot), Some(settings), Some(focus), Some(store)) =>
        Some(
          AutopilotControllers(
            autopilot,
            store,
            approvals,
            AutopilotGoals(approvalProposals, goals, focus),
            AutopilotProgressFacts(goals, goalObjectives),
            AutopilotIngests(subjects, recheckSchedule, clock),
            Live.fixed(AutopilotControllers.Settings(settings.rules, settings.digestHour)),
            clock,
            mediaTransactions
          )
        )
      case _ => None
  lazy val autopilotHandlers: AutopilotHandlers = AutopilotHandlers(autopilotControllers, authorizer)

  def managerTick(settings: ManagersConfig.Settings): Either[Problems, Unit] =
    given Creator = Creator.Automated(
      Creator.Part.Known(Creator.Plugin("engine")),
      Creator.Part.Known(Creator.Workflow("managers")),
      Creator.Part.Known(Creator.Agent.Code),
      Creator.Part.Known(Creator.Surface.Internal)
    )
    (managerStore, scheduleStore, runStorage, modelSpending, runSupervisor.flatMap(_.lease), settings.running) match
      case (Some(store), Some(schedules), Some(storage), Some(spending), Some(lease), ManagersConfig.Running.On) =>
        managerRound(store, schedules, storage, spending, lease, settings)
      case (_, _, _, _, _, ManagersConfig.Running.On | ManagersConfig.Running.Off) => Right(())

  private def managerRound(
      store: ManagerService,
      schedules: ScheduleService,
      storage: RunStorage,
      spending: ModelSpending,
      lease: Lease,
      settings: ManagersConfig.Settings
  )(using Creator): Either[Problems, Unit] =
    runEngine match
      case None         => Right(())
      case Some(engine) =>
        val kinds = agentRegistry.kinds
        val busy = Housekeeping.Maintenance(backups.permit, housekeeping)
        val chores = autopilotStore match
          case Some(autopilot) =>
            Housekeeper(
              autopilot,
              agentRegistry.contributions.housework ++ housekeeping.entries ++ autopilotWork ++
                seedingParts.map(_ => seedingPasses).toVector ++ watchBacklog.map(_ => backlogDrains).toVector,
              busy,
              clock
            )
          case None => Supervisor.Chores.none
        for
          passes <- scheduler.flatMap(_.toRight(NonEmptyVector.one(Composition.Unconfigured.Scheduler)))
          _ <- storage.leases.fenced(lease)(Supervisor.ensured(store, kinds))
          listed <- store.listed
          _ = modelStandingRefresh.refreshed(listed, kinds)
          report <- Supervisor(
            store,
            storage.runs,
            engine,
            storage.leases,
            schedules,
            kinds,
            managerDecisions,
            RaisedTasks(queues, summon[Creator]),
            passes,
            settings.supervisor,
            new Supervisor.Caps:
              def run: Either[Problems, Budgets.PerRun] = spending.spending.map(_.budgets.run)
            ,
            clock,
            HeldSources(sources)
          ).tick(lease, chores)
        yield report.failures.foreach(failure =>
          Logger.root.warn(s"manager tick: ${failure.manager.toString}: ${failure.problems.toString}")
        )

  lazy val modelStanding: ModelStandingCell = ModelStandingCell()

  lazy val modelStandingRefresh: ModelStandingCell.Refresh = modelChoice match
    case Some(choice) =>
      ModelStandingCell.Selected(choice.selection, modelStanding, schedulerPoolCaps.getOrElse(Map.empty))
    case None => ModelStandingCell.Refresh.unchanged

  lazy val scheduler: Either[Problems, Option[SchedulerService]] =
    (schedulerStore, schedulerSettings, managerStore) match
      case (Some(store), Some(read), Some(managers)) =>
        val kinds = managerKinds
        read
          .settings(kinds.flatMap(_.items).map(_.job).distinctBy(_.wire))
          .map(settings =>
            Some(
              store.service(
                SchedulerSnapshots(
                  managers,
                  runStorage.map(_.runs),
                  focusStore,
                  goals,
                  subjects,
                  agentRegistry.contributions.objectives,
                  kinds,
                  clock,
                  Some(
                    SchedulerStanding(
                      admissions,
                      runStorage.map(_.journal),
                      managersSettings.flatMap(_.dailyCap),
                      clock
                    )
                  ),
                  modelStanding
                ),
                settings
              )
            )
          )
      case _ => Right(None)

  lazy val runOwners: RunOwners = RunOwners(ids)

  val runSupervisor: Option[RunSupervisor] =
    (runEngine, runStorage, modelSpending, runSupervision) match
      case (Some(engine), Some(storage), Some(spending), Some(policy)) =>
        given Creator = Creator.unrecorded
        val supervisor: RunSupervisor = DurableSupervisor(
          engine,
          storage.leases,
          runOwners,
          policy,
          StepTokens(runTokens, authorizer, spending.tokenGrace),
          new DurableWorker.Reporter:
            def report(problems: Problems): Unit =
              Logger.root.error(s"run supervision failed: ${problems.toString}")
        )
        Some(supervisor)
      case _ => None

  lazy val runEngine: Option[Engine] =
    (runStorage, modelSpending, runWatchdog, runSupervision) match
      case (Some(storage), Some(spending), Some(watchdog), Some(policy)) =>
        val retention = new Live[Option[RunRetention]]:
          def current: Option[RunRetention] = policy.current.retention
        val programs: Engine.Workflows = runGraph match
          case Some(graph) =>
            val versions: Vector[(RunJobs.Pipeline, RunJobs.Version)] =
              agentRegistry.programs.map(program => program.pipeline -> program.version)
            RunGenerations(
              graph,
              new RunGenerations.Programs:
                def pipelines: Set[RunJobs.Pipeline] = versions.map((pipeline, _) => pipeline).toSet
                override def validate(request: RunService.Request): Either[Problems, RunService.Request] =
                  RunOptionsParser.read(request.params) match
                    case Left(problems) => Left(problems)
                    case Right(_)       =>
                      runAdmission
                        .admitted(request, agentRegistry.contributions.workflows)
                        .flatMap(targeted =>
                          agentRegistry.programs.find(_.pipeline == targeted.pipeline) match
                            case Some(program) => program.admitted(targeted)
                            case None          => Right(targeted)
                        )
                override def version(pipeline: RunJobs.Pipeline): Option[RunJobs.Version] =
                  versions.collectFirst { case (registered, version) if registered == pipeline => version }
                def run(record: RunService.Record, steps: RunSteps)(using Hot.Pinned): Either[RunSteps.Halt, Unit] =
                  spending.retained match
                    case Left(problems) => Left(RunSteps.Halt.Pause(problems))
                    case Right(priced)  =>
                      val fixed = new ReservingClients.Settings:
                        def spending: Either[Problems, Spending] = Right(priced)
                      val clients: PluginModelClients = PluginModelClients(
                        Live.fixed(plugins.retained),
                        pluginGuard,
                        pluginHttp,
                        modelListening,
                        modelRuntimes
                      )
                      assembledPrograms(
                        clients,
                        fixed,
                        Live.fixed(agentGeneration.retained),
                        Live.fixed(spending.steps.retained),
                        spending.tokenGrace,
                        storage.journal
                      )
                        .run(record, steps)
            )
          case None =>
            assembledPrograms(
              pluginModels,
              spending.settings,
              agentGeneration,
              spending.steps,
              spending.tokenGrace,
              storage.journal
            )
        val engine: Engine = Engine(
          storage.runs,
          storage.journal,
          storage.leases,
          programs,
          clock,
          SharedMemory(),
          RunErrors(answers, ids),
          watchdog,
          retention,
          Some(runApprovals),
          runDrain
        )
        Some(engine)
      case _ => None

  private lazy val runDrain: Engine.Drain = autopilotStore match
    case Some(autopilot) => AutopilotDrain(autopilot)
    case None            => Engine.Drain.never

  private def assembledPrograms(
      clients: ModelClients,
      spending: ReservingClients.Settings,
      generation: Live[AgentGeneration],
      limits: Live[ModelStep.Limits],
      grace: Live[RunToken.Grace],
      journal: StepJournal
  ): Engine.Workflows = RunPrograms(
    agentRegistry.programs,
    RunStarters(managerKinds),
    agentRegistry.contributions,
    authorizer,
    StepTokens(runTokens, authorizer, grace),
    RunBudgetClients(clients, admissions, spending, clock, journal),
    spending,
    RunWhole(generation),
    limits,
    selection = modelChoice match
      case Some(choice) => choice.selection
      case None         => RunSelection.unconfigured
    ,
    options = Some(RunOptionsParser),
    admission = runAdmission
  )

  private lazy val runAdmission: RunAdmission =
    RunAdmission(
      ServerRunTargets(sources, articles, goals, managerStore),
      modelChoice match
        case Some(choice) => choice.selection
        case None         => RunAdmission.Models.unchecked
      ,
      RunOptionsParser
    )

  lazy val pluginModels: PluginModelClients =
    PluginModelClients(plugins, pluginGuard, pluginHttp, modelListening, modelRuntimes)
  lazy val models: ReservingClients =
    modelSpending match
      case Some(spending) => ReservingClients(pluginModels, admissions, spending.settings, None, clock)
      case None           =>
        ReservingClients(pluginModels, admissions, ReservingClients.Settings.unconfigured, None, clock)
  lazy val quotaGuard: Gated[QuotaGuardInfo, QuotaGuardInfo.Reply]^ =
    val controller = modelSpending match
      case Some(spending) =>
        QuotaGuardControllers(runTokens, spending.pools, spending.plans, mediaTransactions, authorizer, clock)
      case None => QuotaGuardControllers.unavailable(runTokens, authorizer)
    new Gated[QuotaGuardInfo, QuotaGuardInfo.Reply]:
      def answer(
          input: QuotaGuardInfo,
          authorization: Option[Gated.Authorization],
          human: => Either[Problems, Principal]
      ): Either[Problems, QuotaGuardInfo.Reply] =
        requestAdmission(QuotaGuardOperations.operation(QuotaGuardOperations.Claude).id)(
          controller.answer(input, authorization, human)
        )

  private lazy val modelChoice: Option[ModelChoiceWiring] = modelSpending match
    case Some(spending) =>
      val reader = PluginPlanReader(pluginModels, spending.probe, spending.plans, clock)
      val plans = PlanRefresh(spending.pools, reader, spending.plans, clock)
      val picker = ModelPicker(models, spending.settings, admissions, plans, spending.cooldowns, clock)
      Some(ModelChoiceWiring(plans, picker, RunSelection(spending.saved, spending.defaults, picker, RunOptionsParser)))
    case None => None

  lazy val modelHandlers: Handlers[ModelOperations] = (modelSpending, modelChoice) match
    case (Some(spending), Some(choice)) =>
      ModelHandlers(
        ModelControllers(
          spending.saved,
          spending.defaults,
          choice.picker,
          spending.pools,
          choice.plans,
          spending.plans,
          clock,
          contributions,
          ModelControllers.Engine(
            agentRegistry.contributions.workflows.map(_.id),
            schedulerSettings.map(_.maxRuns)
          )
        ),
        ProviderControllers(
          spending.saved,
          spending.defaults,
          choice.picker,
          models,
          spending.settings,
          ProbeSubjects(sources, promptSource),
          ProbeTools(agentRegistry.contributions),
          JsonAnswer.of[ProbeInfo.Answer](ProviderControllers.shape),
          spending.steps,
          clock
        ),
        authorizer
      )
    case _ =>
      new Handlers[ModelOperations]:
        def answer[I, O](operation: ModelOperations[I, O], input: I, principal: Principal): Either[Problems, O] =
          Left(NonEmptyVector.one(Spending.Problem.Unconfigured))
  lazy val gazetteerControllers: GazetteerControllers =
    new GazetteerControllers(gazetteer, gazetteerFiles, jobs, runner, gazetteerLimits, registeredGazetteers)
  lazy val gazetteerHandlers: GazetteerHandlers =
    new GazetteerHandlers(gazetteerControllers, authorizer)
  lazy val formatting: FormatControllers = FormatControllers(sources, sourceArticles, MarkdownParser.tables)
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
  lazy val libraryControllers: LibraryControllers = DI.wire[LibraryControllers]
  lazy val noteImports: NoteImportService = NoteImportService(mediaTransactions, sources, assets)
  def noteSeed(files: Files^): NoteSeed^ =
    NoteSeed(files, NoteFiles(files, sourceNotes, figureMeasure, assetLimit), noteImports, sources)
  lazy val notePublication: NotePublication = NotePublication(noteImports, figureMeasure, assetLimit)
  lazy val writingControllers: WritingControllers = DI.wire[WritingControllers]
  lazy val ingestControllers: IngestControllers =
    IngestControllers(sources, originals, ingestQueue, CorpusDocuments(corpus, uploadLimit))
  lazy val ingestHandlers: IngestHandlers = DI.wire[IngestHandlers]
  lazy val libraryHandlers: LibraryHandlers =
    LibraryHandlers(libraryControllers, writingControllers, formatting, authorizer, pictureViews.sources)
  lazy val searchControllers: SearchControllers = DI.wire[SearchControllers]
  lazy val searchHandlers: SearchHandlers = DI.wire[SearchHandlers]
  lazy val queryControllers: QueryControllers = DI.wire[QueryControllers]
  lazy val queryHandlers: QueryHandlers = DI.wire[QueryHandlers]
  lazy val pictureControllers: PictureControllers = PictureControllers(mediaReads, pictures, pictureLimits)
  lazy val pictureHandlers: PictureHandlers = PictureHandlers(pictureControllers, authorizer)
  lazy val figureControllers: FigureControllers = FigureControllers(mediaReads, assets, LibraryControllers.wire)
  lazy val licenceControllers: LicenceControllers = LicenceControllers(figureLicences)
  lazy val licenceHandlers: LicenceHandlers = LicenceHandlers(licenceControllers, authorizer)
  lazy val coverControllers: CoverControllers^ = CoverControllers(covers, coverFiles, pictureControllers)
  lazy val coversControllers: CoversControllers^ =
    val workers = new CoversControllers.Workers:
      def retained: CoverRun^ = coverRun()
    CoversControllers(workers, mediaRunner, CoverReports(answers), JobsControllers.info)
  lazy val coverHandlers: CoverHandlers^ = CoverHandlers(coverControllers, coversControllers, authorizer)
  lazy val figureUploads: FigureUploads = FigureUploads(assets, figureMeasure, assetLimit)
  lazy val figureHandlers: FigureHandlers = FigureHandlers(figureControllers, figureUploads, authorizer)
  lazy val iiifControllers: IiifControllers = IiifControllers(assets, ImageRenderer, imageSettings)
  lazy val iiifHandlers: IiifHandlers = IiifHandlers(iiifControllers, authorizer)
  lazy val assetLinkControllers: LinkControllers = LinkControllers(assetLinks)
  lazy val assetLinkHandlers: LinkHandlers = LinkHandlers(assetLinkControllers, authorizer)
  lazy val sourcePages: SourcePages = SourcePages(
    sources = sources,
    findings = findings,
    citations = citations,
    prose = MarkdownHtml.tables,
    resolver = doiResolver,
    images = Some(sourceImages)
  )
  lazy val pages: ServerPages = ServerPages(
    sources = sourcePages,
    authentication = authentication,
    authorizer = authorizer,
    answers = answers,
    build = webBuild
  )
  lazy val articlePages: ArticlePages = ArticlePages(
    articles = articles,
    sources = sources,
    get = getControllers,
    reviews = reviewControllers,
    prose = MarkdownHtml.tables,
    resolver = doiResolver
  )
  lazy val articleRoutes: ArticleRoutes = ArticleRoutes(articlePages, authentication, authorizer, answers, webBuild)
  lazy val basemapRunner: BasemapJobs = new BasemapJobs(basemap, jobs)
  lazy val basemapControllers: BasemapControllers =
    new BasemapControllers(basemap, jobs, basemapRunner, basemapSite)
  lazy val basemapHandlers: BasemapHandlers = new BasemapHandlers(basemapControllers, authorizer)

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
  lazy val recheckControllers: RecheckControllers =
    RecheckControllers(rechecking, acquisitionClock, JobsControllers.info)
  lazy val recheckHandlers: RecheckRoutes = RecheckRoutes(recheckControllers, authorizer)
  lazy val sweeping: Sweeping = Sweeping(
    candidates,
    sources,
    subjects,
    ArticleCandidates(articles),
    worklist,
    searching,
    sweepSettings,
    acquisitionClock
  )
  lazy val sweepHandlers: SweepRoutes = SweepRoutes(SweepControllers(sweeping), authorizer)
  lazy val discoveryControllers: DiscoveryControllers = DiscoveryControllers(discovery, retractions)
  lazy val discoveryHandlers: DiscoveryRoutes = DiscoveryRoutes(discoveryControllers, authorizer)
  lazy val libraryAgentTools: LibraryAgentTools^ =
    LibraryAgentTools(libraryControllers, searchControllers, queryControllers, discoveryControllers, toolResultCaps)
  lazy val researchAgentTools: ResearchAgentTools =
    ResearchAgentTools(getControllers, draftControllers, coverageControllers, toolResultCaps)
  lazy val currencyWorkflow: Option[CurrencyCheck] = currencySettings match
    case None           => None
    case Some(settings) =>
      val services = CurrencyServices(
        goals,
        goalRecords,
        sources,
        discovery.publication,
        ArticleCandidates(articles),
        worklist,
        queues,
        approvals,
        approvalProposals,
        ApprovalSettlement(approvalProposals, approvalEffects, log.answers(answers)),
        approvalPolicy,
        authorizer,
        answers,
        settings,
        clock
      )
      Some(
        CurrencyCheck(
          CurrencyCheck.Owner(
            sources = services,
            proposals = services,
            acquisition = services,
            log = services,
            messages = services,
            savepoints = mediaTransactions
          ),
          CurrencyUpstream(discovery, authorizer, settings),
          WorkflowStorage.currency
        )
      )
  lazy val goalWorkflow: Option[GoalPlanning] = (goalPlanning, modelChoice) match
    case (Some(inputs), Some(choice)) =>
      Some(
        GoalPlanningWiring(
          goals,
          goalRecords,
          sources,
          worklist,
          queues,
          search,
          GoalLinkTitles(sources, articles),
          approvalProposals,
          mediaTransactions,
          discovery,
          authorizer,
          answers,
          inputs.settings,
          choice.selection,
          promptSource,
          clock
        ).program
      )
    case _ => None

  lazy val enrichWorkflow: Option[EnrichSource] = (enrichment, modelChoice) match
    case (Some(inputs), Some(choice)) =>
      Some(
        EnrichmentWiring(
          sources,
          articles,
          gazetteer,
          places,
          discovery,
          worklist,
          queues,
          approvals,
          approvalProposals,
          ApprovalSettlement(approvalProposals, approvalEffects, log.answers(answers)),
          approvalPolicy,
          mediaTransactions,
          authorizer,
          answers,
          inputs.settings,
          inputs.placeholder,
          choice.selection,
          promptSource,
          clock,
          placements = findingPlacements
        ).program
      )
    case _ => None

  lazy val acquisitionWorkflow: Option[AcquisitionSweep] = (acquisitionPlan, modelChoice) match
    case (Some(inputs), Some(choice)) =>
      Some(
        AcquisitionWiring(
          goals,
          goalRecords,
          sources,
          candidates,
          sweeping,
          discovery,
          fetching,
          ingestQueue,
          worklist,
          queues,
          mediaTransactions,
          authorizer,
          answers,
          inputs.settings,
          choice.selection,
          promptSource,
          ManagerIngests(managerStore),
          watchBacklog,
          clock
        ).program
      )
    case _ => None
  lazy val hintWorkflow: Option[HintReading] = (goalPlanning, modelChoice, hintBook, managerStore) match
    case (Some(inputs), Some(choice), Some(book), Some(store)) =>
      val settings = new Live[HintPlanner.Settings]:
        def current: HintPlanner.Settings =
          HintPlanner.Settings(inputs.settings.current.steps, inputs.settings.current.limit)
      Some(
        HintReading(
          HintRecorder(store, book, RunOptionsParser, HintStorage.approvals),
          HintPlanner(
            managerKinds,
            promptSource,
            HintPlanner.answer(JsonAnswer.of[HintAnswer](HintPlanner.shape)),
            HintStorage.checkpoints,
            settings,
            choice.selection,
            answers
          ),
          HintStorage.checkpoints
        )
      )
    case _ => None
  lazy val inferFilterWorkflow: Option[InferFilter] = (researchWorkflows, modelChoice) match
    case (Some(inputs), Some(choice)) =>
      Some(
        ResearchWorkflowsWiring(
          articles,
          sources,
          search,
          approvals,
          approvalProposals,
          ApprovalSettlement(approvalProposals, approvalEffects, log.answers(answers)),
          approvalPolicy,
          queues,
          authorizer,
          inputs,
          choice.selection,
          promptSource,
          clock
        ).inferFilter
      )
    case _ => None
  lazy val reviewArticleWorkflow: Option[ReviewArticle] = (researchWorkflows, modelChoice) match
    case (Some(inputs), Some(choice)) =>
      Some(
        ResearchWorkflowsWiring(
          articles,
          sources,
          search,
          approvals,
          approvalProposals,
          ApprovalSettlement(approvalProposals, approvalEffects, log.answers(answers)),
          approvalPolicy,
          queues,
          authorizer,
          inputs,
          choice.selection,
          promptSource,
          clock
        ).reviewArticle(
          ResearchWorkflowsWiring.Reviewing(
            articleWriting,
            ledgers,
            coverage,
            CritiqueService(CritiqueService.Site(articles, sources, citations)),
            drafts,
            articleFormatting
          )
        )
      )
    case _ => None

  private lazy val runChildren: CompileArticle.Children = new CompileArticle.Children:
    def started(parent: RunService.Record, child: RunService.Request)(using
        Creator
    ): Either[Problems, RunService.Record] =
      (runEngine, runStorage, modelSpending) match
        case (Some(engine), Some(storage), Some(spending)) =>
          for
            held <- storage.leases.holder(Lease.Name.agents)
            lease <- held.toRight(NonEmptyVector.one(RunControllers.Refused.Unavailable))
            caps <- spending.spending.map(_.budgets.run)
            record <- engine.start(
              lease,
              child
                .modify(_.specification.budgetUsd)
                .setTo(Some(RunJobs.BudgetUsd.lift.carried(caps.usd)))
                .modify(_.specification.budgetTokens)
                .setTo(Some(RunJobs.BudgetTokens.lift.carried(caps.tokens)))
            )
          yield record
        case _ => Left(NonEmptyVector.one(RunControllers.Refused.Unavailable))

  lazy val compileArticleWorkflow: Option[CompileArticle] = (researchWorkflows, modelChoice) match
    case (Some(inputs), Some(choice)) =>
      Some(
        ResearchWorkflowsWiring(
          articles,
          sources,
          search,
          approvals,
          approvalProposals,
          ApprovalSettlement(approvalProposals, approvalEffects, log.answers(answers)),
          approvalPolicy,
          queues,
          authorizer,
          inputs,
          choice.selection,
          promptSource,
          clock
        ).compileArticle(
          ResearchWorkflowsWiring.Compiling(articleWriting, drafts, citations, goalRecords, runChildren)
        )
      )
    case _ => None

  lazy val proposeArticlesWorkflow: Option[ProposeArticles] = (researchWorkflows, modelChoice) match
    case (Some(inputs), Some(choice)) =>
      Some(
        ResearchWorkflowsWiring(
          articles,
          sources,
          search,
          approvals,
          approvalProposals,
          ApprovalSettlement(approvalProposals, approvalEffects, log.answers(answers)),
          approvalPolicy,
          queues,
          authorizer,
          inputs,
          choice.selection,
          promptSource,
          clock
        ).proposeArticles(
          goals,
          managerStore.fold(ProposeArticles.Planned.none)(store => PlannedCompiles(store, CompileSpecs))
        )
      )
    case _ => None

  lazy val agentRegistry: AgentRegistry^ = AgentRegistry(
    libraryAgentTools,
    researchAgentTools,
    approvalEffects,
    workflowDefinitions = currencyWorkflow.toVector.map(_ => CurrencyCheck.definition) ++
      goalWorkflow.toVector.map(_ => GoalPlanning.definition) ++ enrichWorkflow.toVector.map(_ =>
        EnrichSource.definition
      ) ++ acquisitionWorkflow.toVector.map(_ => AcquisitionSweep.definition) ++
      inferFilterWorkflow.toVector.map(_ => InferFilter.definition) ++
      reviewArticleWorkflow.toVector.map(_ => ReviewArticle.definition) ++
      compileArticleWorkflow.toVector.map(_ => CompileArticle.definition) ++
      proposeArticlesWorkflow.toVector.map(_ => ProposeArticles.definition) ++
      hintWorkflow.toVector.map(_ => HintReading.definition),
    programs = currencyWorkflow.toVector ++ goalWorkflow.toVector ++ enrichWorkflow.toVector ++
      acquisitionWorkflow.toVector ++ inferFilterWorkflow.toVector ++ reviewArticleWorkflow.toVector ++
      compileArticleWorkflow.toVector ++ proposeArticlesWorkflow.toVector ++ hintWorkflow.toVector,
    objectives = goalObjectives,
    managerKinds = managerKinds
  )
  lazy val goalObjectives: Vector[ObjectiveProgress] = Vector(
    ArticleObjectives(
      goals,
      ledgers,
      subjects,
      managerStore.fold(ArticleObjectives.Compiles.none)(store => PlannedCompiles(store, CompileSpecs))
    ),
    SourceObjectives(goals)
  )
  lazy val agentTrees: TreeGenerator =
    BundledTrees(agentGeneration, agentHomes, agentRegistry.offered, clock, promptSource)
  lazy val lentTools: Mcp.Gate =
    LentTools(AgentGateway(runTokens, agentRegistry.contributions))
  lazy val agentTreeControllers: AgentTreeControllers = AgentTreeControllers(agentTrees)
  lazy val agentHandlers: AgentHandlers = AgentHandlers(agentTreeControllers, authorizer)
  lazy val acquiring: Acquiring = Acquiring(
    sources,
    discovery,
    fetching,
    ingestQueue,
    acquirePolicy,
    BrowserAcquiring(worklist, attempts, fetching, acquisitionClock)
  )
  lazy val acquireControllers: AcquireControllers = AcquireControllers(acquiring)
  lazy val acquireHandlers: AcquireRoutes = AcquireRoutes(acquireControllers, authorizer)
  lazy val logControllers: LogControllers = LogControllers(log.service, clock, log.pages)
  lazy val logHandlers: LogHandlers = LogHandlers(logControllers, authorizer)

  lazy val collections: Collections = Collections(
    sources,
    PluginCollections(plugins, Guarded(collectionCallBudget, clock, ProviderCalled.Journal.none)),
    originals,
    ingestQueue
  )
  lazy val collectionsControllers: CollectionsControllers = CollectionsControllers(collections, sources, answers)
  lazy val collectionsHandlers: CollectionsRoutes = CollectionsRoutes(collectionsControllers, authorizer)

  private[server] def options: NettySyncServerOptions =
    NettySyncServerOptions.customiseInterceptors
      .decodeFailureHandler(registry.decodeFailures)
      .prependInterceptor(Composition.stamped(webBuild))
      .prependInterceptor(Composition.contained)
      .prependInterceptor(log.requests)
      .options

  private[server] def transport(base: NettyConfig): NettyConfig =
    val limit: Composition.BodyLimit = Composition.BodyLimit.lift.carried(uploadLimit)
    val refusal = Composition.BodyLimit.refusal(limit, registry)
    val streamed = Composition.BodyLimit.streamed
    base.initPipeline(
      BodyCap.installed(
        registry.documented(IngestOperations).map(BodyCap.Route.of(_, limit, refusal)) ++
          registry.documented(BundleOperations).map(BodyCap.Route.of(_, streamed, refusal)) :+
          BodyCap.Route.everything(limit, refusal)
      )
    )

  private[server] def documented: Vector[AnyEndpoint] =
    references.flatMap(_.endpoint)

  private[server] def references: Vector[OperationReference] =
    registry.references(InstanceOperations) ++
      registry.references(AboutOperations) ++
      registry.references(PluginsOperations) ++
      registry.references(SettingsOperations) ++
      registry.references(PersonalOperations) ++
      registry.references(PeriodsOperations) ++
      registry.references(PlacesOperations) ++
      registry.references(EventsOperations) ++
      registry.references(EvidenceOperations) ++
      registry.references(GazetteerOperations) ++
      registry.references(EventCataloguesOperations) ++
      registry.references(JobsOperations) ++
      registry.references(CreditOperations) ++
      registry.references(BackupOperations) ++
      registry.references(BundleOperations) ++
      registry.references(MergeOperations) ++
      registry.references(MaintenanceOperations) ++
      registry.references(StorageOperations) ++
      registry.references(MirrorOperations) ++
      registry.references(LintOperations) ++
      registry.references(SeedOperations) ++
      registry.references(QueueOperations) ++
      registry.references(GoalOperations) ++
      registry.references(AgentStateOperations) ++
      registry.references(RunOperations) ++
      registry.references(ManagerOperations) ++
      registry.references(SchedulerOperations) ++
      registry.references(AutopilotOperations) ++
      registry.references(ApprovalOperations) ++
      registry.references(ActivityOperations) ++
      registry.references(AgentOperations) ++
      registry.references(ModelOperations) ++
      registry.references(QuotaGuardOperations) ++
      registry.references(LibraryOperations) ++
      registry.references(SearchOperations) ++
      registry.references(QueryOperations) ++
      registry.references(PictureOperations) ++
      registry.references(AssetOperations) ++
      registry.references(FigureOperations) ++
      registry.references(CoverOperations) ++
      registry.references(ImportOperations) ++
      registry.references(IiifOperations) ++
      registry.references(AssetLinkOperations) ++
      registry.references(IngestOperations) ++
      registry.references(ArticleOperations) ++
      registry.references(ResolveOperations) ++
      registry.references(AcquisitionOperations) ++
      registry.references(RecheckOperations) ++
      registry.references(BacklogOperations) ++
      registry.references(SweepOperations) ++
      registry.references(DiscoveryOperations) ++
      registry.references(AcquireOperations) ++
      registry.references(CollectionsOperations) ++
      registry.references(BasemapOperations) ++
      registry.references(MapTilesOperations) ++
      registry.references(LogOperations)

  private[server] def endpoints(using
      transport: StreamResponse.Transport = StreamResponse.Transport.unavailable
  ): Vector[ServerEndpoint[Any, Identity]] =
    admitted[InstanceOperations](InstanceOperations, instanceHandlers) ++
      admitted[AboutOperations](AboutOperations, aboutHandlers) ++
      admitted[PluginsOperations](PluginsOperations, pluginsHandlers) ++
      admitted[SettingsOperations](SettingsOperations, settingsHandlers) ++
      admitted[PersonalOperations](PersonalOperations, marksHandlers) ++
      admitted[PeriodsOperations](PeriodsOperations, periodsHandlers) ++
      admitted[GazetteerOperations](GazetteerOperations, gazetteerHandlers) ++
      admitted[EventCataloguesOperations](EventCataloguesOperations, eventCatalogues) ++
      admitted[PlacesOperations](PlacesOperations, placesHandlers) ++
      admitted[EvidenceOperations](EvidenceOperations, evidenceHandlers) ++
      admitted[EventsOperations](EventsOperations, eventsHandlers) ++
      admitted[JobsOperations](JobsOperations, jobsHandlers) ++
      admitted[CreditOperations](CreditOperations, creditHandlers) ++
      admitted[BackupOperations](BackupOperations, backupHandlers) ++
      admitted[BundleOperations](BundleOperations, bundleHandlers) ++
      admitted[MergeOperations](MergeOperations, mergeHandlers) ++
      admitted[MaintenanceOperations](MaintenanceOperations, maintenanceHandlers) ++
      admitted[StorageOperations](StorageOperations, storageHandlers) ++
      admitted[MirrorOperations](MirrorOperations, mirrorHandlers) ++
      admitted[LintOperations](LintOperations, lintHandlers) ++
      admitted[SeedOperations](SeedOperations, seedHandlers) ++
      admitted[AcquisitionOperations](AcquisitionOperations, acquisitionHandlers) ++
      admitted[QueueOperations](QueueOperations, queueHandlers) ++
      admitted[GoalOperations](GoalOperations, goalHandlers) ++
      admitted[AgentStateOperations](AgentStateOperations, agentStateHandlers) ++
      admitted[RunOperations](RunOperations, runHandlers) ++
      admitted[ManagerOperations](ManagerOperations, managerHandlers) ++
      admitted[SchedulerOperations](SchedulerOperations, schedulerHandlers) ++
      admitted[AutopilotOperations](AutopilotOperations, autopilotHandlers) ++
      admitted[ApprovalOperations](ApprovalOperations, approvalHandlers) ++
      admitted[ActivityOperations](ActivityOperations, activityHandlers) ++
      admitted[AgentOperations](AgentOperations, agentHandlers) ++
      admitted[ModelOperations](ModelOperations, modelHandlers) ++
      Vector(registry.gatedRest(QuotaGuardOperations, QuotaGuardOperations.Claude, quotaGuard)) ++
      admitted[LibraryOperations](LibraryOperations, libraryHandlers) ++
      admitted[SearchOperations](SearchOperations, searchHandlers) ++
      admitted[QueryOperations](QueryOperations, queryHandlers) ++
      admitted[ImportOperations](ImportOperations, importHandlers) ++
      admitted[PictureOperations](PictureOperations, pictureHandlers) ++
      admitted[AssetOperations](AssetOperations, figureHandlers) ++
      admitted[FigureOperations](FigureOperations, licenceHandlers) ++
      admitted[CoverOperations](CoverOperations, coverHandlers) ++
      admitted[IiifOperations](IiifOperations, iiifHandlers) ++
      admitted[AssetLinkOperations](AssetLinkOperations, assetLinkHandlers) ++
      admitted[IngestOperations](IngestOperations, ingestHandlers).map { endpoint =>
        val limit: Composition.BodyLimit = Composition.BodyLimit.lift.carried(uploadLimit)
        Composition.BodyLimit.bounded(limit, endpoint)
      } ++
      admitted[ArticleOperations](ArticleOperations, articleHandlers) ++
      admitted[ResolveOperations](ResolveOperations, resolveHandlers) ++
      admitted[RecheckOperations](RecheckOperations, recheckHandlers) ++
      admitted[BacklogOperations](BacklogOperations, backlogHandlers) ++
      admitted[SweepOperations](SweepOperations, sweepHandlers) ++
      admitted[DiscoveryOperations](DiscoveryOperations, discoveryHandlers) ++
      admitted[AcquireOperations](AcquireOperations, acquireHandlers) ++
      admitted[CollectionsOperations](CollectionsOperations, collectionsHandlers) ++
      admitted[BasemapOperations](BasemapOperations, basemapHandlers) ++
      admitted[MapTilesOperations](MapTilesOperations, mapTilesHandlers) ++
      admitted[LogOperations](LogOperations, logHandlers)

  private[server] def tools: Vector[Tool] =
    registry.tools[InstanceOperations](InstanceOperations, Tool.Rendering.of(InstanceOperations)) ++
      registry.tools[AboutOperations](AboutOperations, Tool.Rendering.of(AboutOperations)) ++
      registry.tools[PluginsOperations](PluginsOperations, Tool.Rendering.of(PluginsOperations)) ++
      registry.tools[SettingsOperations](SettingsOperations, Tool.Rendering.of(SettingsOperations)) ++
      registry.tools[PersonalOperations](PersonalOperations, Tool.Rendering.of(PersonalOperations)) ++
      registry.tools[PeriodsOperations](PeriodsOperations, Tool.Rendering.of(PeriodsOperations)) ++
      registry.tools[PlacesOperations](PlacesOperations, Tool.Rendering.of(PlacesOperations)) ++
      registry.tools[EventsOperations](EventsOperations, eventRendering) ++
      registry.tools[EvidenceOperations](EvidenceOperations, Tool.Rendering.of(EvidenceOperations)) ++
      registry.tools[GazetteerOperations](GazetteerOperations, Tool.Rendering.of(GazetteerOperations)) ++
      registry
        .tools[EventCataloguesOperations](EventCataloguesOperations, Tool.Rendering.of(EventCataloguesOperations)) ++
      registry.tools[JobsOperations](JobsOperations, Tool.Rendering.of(JobsOperations)) ++
      registry.tools[CreditOperations](CreditOperations, Tool.Rendering.of(CreditOperations)) ++
      registry.tools[BackupOperations](BackupOperations, Tool.Rendering.of(BackupOperations)) ++
      registry.tools[BundleOperations](BundleOperations, Tool.Rendering.of(BundleOperations)) ++
      registry.tools[MergeOperations](MergeOperations, Tool.Rendering.of(MergeOperations)) ++
      registry.tools[MaintenanceOperations](MaintenanceOperations, Tool.Rendering.of(MaintenanceOperations)) ++
      registry.tools[StorageOperations](StorageOperations, Tool.Rendering.of(StorageOperations)) ++
      registry.tools[MirrorOperations](MirrorOperations, Tool.Rendering.of(MirrorOperations)) ++
      registry.tools[LintOperations](LintOperations, Tool.Rendering.of(LintOperations)) ++
      registry.tools[SeedOperations](SeedOperations, Tool.Rendering.of(SeedOperations)) ++
      registry.tools[QueueOperations](QueueOperations, Tool.Rendering.of(QueueOperations)) ++
      registry.tools[GoalOperations](GoalOperations, Tool.Rendering.of(GoalOperations)) ++
      registry.tools[AgentStateOperations](AgentStateOperations, Tool.Rendering.of(AgentStateOperations)) ++
      registry.tools[RunOperations](RunOperations, Tool.Rendering.of(RunOperations)) ++
      registry.tools[ManagerOperations](ManagerOperations, Tool.Rendering.of(ManagerOperations)) ++
      registry.tools[SchedulerOperations](SchedulerOperations, Tool.Rendering.of(SchedulerOperations)) ++
      registry.tools[AutopilotOperations](AutopilotOperations, Tool.Rendering.of(AutopilotOperations)) ++
      registry.tools[ApprovalOperations](ApprovalOperations, Tool.Rendering.of(ApprovalOperations)) ++
      registry.tools[ActivityOperations](ActivityOperations, Tool.Rendering.of(ActivityOperations)) ++
      registry.tools[AgentOperations](AgentOperations, Tool.Rendering.of(AgentOperations)) ++
      registry.tools[ModelOperations](ModelOperations, Tool.Rendering.of(ModelOperations)) ++
      registry.tools[LibraryOperations](LibraryOperations, Tool.Rendering.of(LibraryOperations)) ++
      registry.tools[IngestOperations](IngestOperations, Tool.Rendering.of(IngestOperations)) ++
      registry.tools[SearchOperations](SearchOperations, Tool.Rendering.of(SearchOperations)) ++
      registry.tools[QueryOperations](QueryOperations, Tool.Rendering.of(QueryOperations)) ++
      registry.tools[PictureOperations](PictureOperations, Tool.Rendering.of(PictureOperations)) ++
      registry.tools[AssetOperations](AssetOperations, Tool.Rendering.of(AssetOperations)) ++
      registry.tools[CoverOperations](CoverOperations, Tool.Rendering.of(CoverOperations)) ++
      registry.tools[ImportOperations](ImportOperations, Tool.Rendering.of(ImportOperations)) ++
      registry.tools[AssetLinkOperations](AssetLinkOperations, Tool.Rendering.of(AssetLinkOperations)) ++
      registry.tools[ArticleOperations](ArticleOperations, Tool.Rendering.of(ArticleOperations)) ++
      registry.tools[AcquisitionOperations](AcquisitionOperations, Tool.Rendering.of(AcquisitionOperations)) ++
      registry.tools[RecheckOperations](RecheckOperations, Tool.Rendering.of(RecheckOperations)) ++
      registry.tools[BacklogOperations](BacklogOperations, Tool.Rendering.of(BacklogOperations)) ++
      registry.tools[SweepOperations](SweepOperations, Tool.Rendering.of(SweepOperations)) ++
      registry.tools[DiscoveryOperations](DiscoveryOperations, Tool.Rendering.of(DiscoveryOperations)) ++
      registry.tools[AcquireOperations](AcquireOperations, Tool.Rendering.of(AcquireOperations)) ++
      registry.tools[CollectionsOperations](CollectionsOperations, Tool.Rendering.of(CollectionsOperations)) ++
      registry.tools[LogOperations](LogOperations, Tool.Rendering.of(LogOperations))

  private[server] def served(using
      transport: StreamResponse.Transport = StreamResponse.Transport.unavailable
  ): Vector[ServerEndpoint[Any, Identity]] =
    val rest = endpoints
    (rest :+ registry.mcp(
      tools,
      rest,
      Mcp.About(name = info.name.shown, version = info.version.shown, path = Vector("mcp")),
      () => mcpLimits.current
    ) :+ registry.gatedMcp(
      lentTools,
      Mcp.About(name = info.name.shown, version = info.version.shown, path = Vector("mcp", "agent")),
      () => mcpLimits.current
    )) ++ articleRoutes.endpoints :+ ApiFallback.route

object Composition:
  enum Unconfigured extends Problem derives CanEqual:
    case Scheduler

    def outcome: Outcome = Outcome.Unavailable

  def cardSettings(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[CardConfig]] =
    graph
      .node[CardConfig](
        Plan.Name("media.cards"),
        Vector.empty,
        Vector(Plan.Key("histmersion.media.same-site-km"), Plan.Key("histmersion.media.card-pictures"))
      )(building =>
        CardConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.media.card-pictures"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def mediaImportSettings(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[ImportConfig]] =
    graph
      .node[ImportConfig](
        Plan.Name("media.imports"),
        Vector.empty,
        Vector(
          Plan.Key("histmersion.media.request-interval-ms"),
          Plan.Key("histmersion.media.timeout-seconds"),
          Plan.Key("histmersion.media.max-retries"),
          Plan.Key("histmersion.media.max-retry-after-seconds"),
          Plan.Key("histmersion.media.max-redirects"),
          Plan.Key("histmersion.media.default-limit"),
          Plan.Key("histmersion.media.max-limit"),
          Plan.Key("histmersion.media.import-batch"),
          Plan.Key("histmersion.media.samples"),
          Plan.Key("histmersion.media.max-bytes")
        )
      )(building =>
        ImportConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.media"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def mediaLicenceSettings(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, Live[LicenceConfig]] =
    graph
      .node[LicenceConfig](
        Plan.Name("media.licences"),
        Vector.empty,
        Vector(
          Plan.Key("histmersion.media.commons"),
          Plan.Key("histmersion.media.depicts"),
          Plan.Key("histmersion.media.met"),
          Plan.Key("histmersion.media.cleveland"),
          Plan.Key("histmersion.media.aic"),
          Plan.Key("histmersion.media.loc"),
          Plan.Key("histmersion.media.pleiades"),
          Plan.Key("histmersion.media.open-context"),
          Plan.Key("histmersion.media.smithsonian"),
          Plan.Key("histmersion.media.europeana"),
          Plan.Key("histmersion.media.collections")
        )
      )(building =>
        LicenceConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.media"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def openLibrarySettings(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, Live[OpenLibraryConfig]] =
    graph
      .node[OpenLibraryConfig](
        Plan.Name("media.open-library"),
        Vector.empty,
        Vector(
          Plan.Key("histmersion.media.covers"),
          Plan.Key("histmersion.media.max-bytes"),
          Plan.Key("histmersion.media.timeout-seconds"),
          Plan.Key("histmersion.media.max-retries"),
          Plan.Key("histmersion.media.max-retry-after-seconds"),
          Plan.Key("histmersion.media.max-redirects")
        )
      )(building =>
        OpenLibraryConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.media.covers"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def illustrationSettings(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, Live[FigurePick.Rules]] =
    graph
      .node[FigurePick.Rules](
        Plan.Name("media.illustrations"),
        Vector.empty,
        Vector(Plan.Key("histmersion.media.illustrations"))
      )(building =>
        IllustrationConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.media.illustrations"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def coverSettings(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[CoverConfig]] =
    graph
      .node[CoverConfig](
        Plan.Name("media.cover-upload"),
        Vector.empty,
        Vector(
          Plan.Key("histmersion.media.max-bytes"),
          Plan.Key("histmersion.media.thumb-px"),
          Plan.Key("histmersion.media.thumbnail-timeout-seconds")
        )
      )(building =>
        CoverConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.media"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def imageSettings(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[Iiif.Settings]] =
    graph
      .node[Iiif.Settings](
        Plan.Name("media.image"),
        Vector.empty,
        Vector(Plan.Key("histmersion.media.image"), Plan.Key("histmersion.server.public-url"))
      )(building =>
        IiifConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.media.image"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def dataRegistry: DataRegistry = Contributions.registry
    .fold(conflict => throw IllegalStateException(conflict.toString), identity)

  private[server] type BodyLimit = BodyLimit.T
  private[server] object BodyLimit extends Newtype[Long, Pure]:
    def bounded(limit: BodyLimit, endpoint: ServerEndpoint[Any, Identity]): ServerEndpoint[Any, Identity] =
      import sttp.tapir.server.model.EndpointExtensions.*
      endpoint.maxRequestBodyLength(unwrap(limit))

    def exceeded(limit: BodyLimit, bytes: Long): Boolean = bytes > unwrap(limit)

    def streamed: BodyLimit = carry(Long.MaxValue)

    def refusal(limit: BodyLimit, registry: Registry): BodyCap.Refusal =
      val (status, error) = registry.oversized(unwrap(limit))
      BodyCap.Refusal(status.code, writeToArray(error))

  def catalogueInfos(conf: EventsConfig): Vector[Event.CatalogueInfo] =
    conf.catalogues.map(c =>
      Event.CatalogueInfo(
        id = Event.CatalogueInfo.Id.lift.carried(c.id),
        title = Event.CatalogueInfo.Title.lift.carried(c.title),
        licence = Event.CatalogueInfo.Licence.lift.carried(c.licence),
        citation = Event.CatalogueInfo.Citation.lift.carried(c.citation),
        home = Event.CatalogueInfo.Home.lift.carried(c.home)
      )
    )

  def contentPolicy: String = "default-src 'none'; frame-ancestors 'none'; sandbox"

  def contained: RequestInterceptor[Identity] =
    RequestInterceptor.transformResult(new RequestResultTransform[Identity]:
      def apply[B](request: ServerRequest, result: RequestResult[B]): RequestResult[B] = result match
        case RequestResult.Response(response, source) =>
          val policed =
            if response.header(WebPage.policyHeader).isDefined then Seq.empty
            else Seq(Header(WebPage.policyHeader, contentPolicy))
          RequestResult.Response[B](
            response.addHeaders(Header("X-Content-Type-Options", "nosniff") +: policed),
            source
          )
        case failure: RequestResult.Failure => failure)

  def stamped(build: BuildId): RequestInterceptor[Identity] =
    RequestInterceptor.transformResult(new RequestResultTransform[Identity]:
      def apply[B](request: ServerRequest, result: RequestResult[B]): RequestResult[B] = result match
        case RequestResult.Response(response, source) =>
          RequestResult.Response[B](
            response.addHeaders(Seq(Header(BuildId.header, BuildId.written(build)))),
            source
          )
        case failure: RequestResult.Failure => failure)

  def listLimit(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[Paging.Size]] =
    personal(graph, Plan.Name("personal.list-limit"), Setting.Key("histmersion.personal.list-limit"))(_.listLimit)

  def noteLength(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[Note.Length]] =
    personal(graph, Plan.Name("personal.note-length"), Setting.Key("histmersion.personal.note-length"))(_.noteLength)

  private def personal[A](graph: Graph[Layers, Http^{}], name: Plan.Name, key: Setting.Key)(
      picked: PersonalConfig -> A
  )(using outbound: Http^): Either[Problems, Live[A]] =
    graph
      .node[A](name, Vector.empty, Vector(Plan.Key.lift.carried(key)))(building =>
        PersonalConfig
          .settings(building.config.resolved)
          .map(picked)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(key)))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def agentStateLimits(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[Scratch.Limits]] =
    graph
      .node[Scratch.Limits](Plan.Name("agents.state"), Vector.empty, Vector(Plan.Key("histmersion.agents.state")))(
        building =>
          AgentStateConfig
            .settings(building.config.resolved)
            .left
            .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.state"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def agentGeneration(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[AgentGeneration]] =
    graph
      .node[AgentGeneration](
        Plan.Name("agents.generation"),
        Vector.empty,
        Vector(
          Plan.Key("histmersion.server.public-url"),
          Plan.Key("histmersion.agents.providers"),
          Plan.Key("histmersion.agents.runtimes")
        )
      )(building =>
        GenerationConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.runtimes"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def runReading(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[RunRead.Settings]] =
    graph
      .node[RunRead.Settings](
        Plan.Name("agents.run-reading"),
        Vector.empty,
        Vector(Plan.Key("histmersion.limits"), Plan.Key("histmersion.agents.run-facet-values"))
      )(building =>
        RunReadConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.run-facet-values"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def runSupervision(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, Live[RunSupervisor.Settings]] =
    graph
      .node[RunSupervisor.Settings](
        Plan.Name("agents.supervision"),
        Vector.empty,
        Vector(
          Plan.Key("histmersion.agents.enabled"),
          Plan.Key("histmersion.agents.max-concurrent-runs"),
          Plan.Key("histmersion.agents.lease"),
          Plan.Key("histmersion.agents.trace")
        )
      )(building =>
        RunSupervisorConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def runWatchdog(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[RunWatchdog.Settings]] =
    graph
      .node[RunWatchdog.Settings](
        Plan.Name("agents.watchdog"),
        Vector.empty,
        Vector(Plan.Key("histmersion.agents.watchdog"), Plan.Key("histmersion.agents.providers"))
      )(building =>
        RunWatchdogConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.watchdog"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def runDocuments(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, RunService.Documents] =
    graph
      .node[RunService.DocumentLimits](
        Plan.Name("agents.run-documents"),
        Vector.empty,
        Vector(Plan.Key("histmersion.agents.run-documents"))
      )(building =>
        RunDocumentConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.run-documents"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => RunDocuments(Live.of(graph, hot)))

  def runTokenGrace(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[RunToken.Grace]] =
    graph
      .node[RunToken.Grace](
        Plan.Name("agents.run-tokens"),
        Vector.empty,
        Vector(Plan.Key("histmersion.agents.run-tokens"))
      )(building =>
        RunTokenConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.run-tokens"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def codexRetention(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[CodexRetention]] =
    graph
      .node[CodexRetention](
        Plan.Name("agents.codex-retention"),
        Vector.empty,
        Vector(Plan.Key("histmersion.agents.providers.codex"), Plan.Key("histmersion.plugin-host.tools.sqlite3"))
      )(building =>
        CodexRetentionConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.providers.codex"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def spendingSettings(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, Live[SpendingConfig.Read]] =
    graph
      .node[SpendingConfig.Read](
        Plan.Name("agents.spending"),
        Vector.empty,
        Vector(Plan.Key("histmersion.agents.budgets"), Plan.Key("histmersion.agents.providers"))
      )(building =>
        SpendingConfig
          .read(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.budgets"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def planSettings(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, Live[PlanRefresh.Settings]] =
    graph
      .node[PlanRefresh.Settings](
        Plan.Name("agents.plans"),
        Vector.empty,
        Vector(Plan.Key("histmersion.agents.quota"), Plan.Key("histmersion.agents.providers"))
      )(building =>
        PlanConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.quota"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def stepLimits(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, Live[ModelStep.Limits]] =
    graph
      .node[ModelStep.Limits](Plan.Name("agents.step"), Vector.empty, Vector(Plan.Key("histmersion.agents.step")))(
        building =>
          StepConfig
            .limits(building.config.resolved)
            .left
            .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.step"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def planProbe(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, Live[PlanRefresh.Probe]] =
    graph
      .node[PlanRefresh.Probe](
        Plan.Name("agents.plans.probe"),
        Vector.empty,
        Vector(Plan.Key("histmersion.agents.quota"), Plan.Key("histmersion.agents.doctor-timeout-seconds"))
      )(building =>
        PlanConfig
          .probe(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.quota"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def modelDefaults(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, Live[ModelSettings.Defaults]] =
    graph
      .node[ModelSettings.Defaults](
        Plan.Name("agents.models"),
        Vector.empty,
        Vector(
          Plan.Key("histmersion.agents.roles"),
          Plan.Key("histmersion.agents.prices"),
          Plan.Key("histmersion.agents.allowances"),
          Plan.Key("histmersion.agents.quota")
        )
      )(building =>
        ModelSettingsConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.roles"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def toolResultCaps(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[ToolResultCap]] =
    graph
      .node[ToolResultCap](Plan.Name("agents.tools"), Vector.empty, Vector(Plan.Key("histmersion.agents.tools")))(
        building =>
          ToolResultCapConfig
            .settings(building.config.resolved)
            .left
            .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.tools"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def mcpLimits(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[Mcp.Limits]] =
    graph
      .node[Mcp.Limits](Plan.Name("mcp.limits"), Vector.empty, Vector(Plan.Key("histmersion.mcp")))(building =>
        McpConfig
          .settings(building.config.resolved)
          .map(read =>
            Mcp.Limits(
              result = Mcp.ResultMaxChars.lift.rewrapped(read.resultMaxChars),
              arguments = Mcp.ArgumentsMaxChars.lift.rewrapped(read.argumentsMaxChars)
            )
          )
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.mcp"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def storageLimits(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[Measurement.Limits]] =
    graph
      .node[Measurement.Limits](
        Plan.Name("storage.limits"),
        Vector.empty,
        Vector(Plan.Key("histmersion.storage.max-entries"), Plan.Key("histmersion.storage.max-millis"))
      )(building =>
        StorageConfig
          .settings(building.config.resolved)
          .map(_.limits)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.storage"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def storageBudgets(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[StorageBudgets]] =
    graph
      .node[StorageBudgets](
        Plan.Name("storage.budgets"),
        Vector.empty,
        Vector(
          Plan.Key("histmersion.storage.ttl-seconds"),
          Plan.Key("histmersion.storage.wait-millis"),
          Plan.Key("histmersion.storage.top-tables"),
          Plan.Key("histmersion.storage.low-free-gb")
        )
      )(building =>
        StorageBudgetsConfig
          .read(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.storage"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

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

  def approvalSettings(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, Live[ApprovalService.Settings]] =
    graph
      .node[ApprovalService.Settings](
        Plan.Name("agents.approvals"),
        Vector.empty,
        Vector(Plan.Key("histmersion.agents.approvals"))
      )(building =>
        ApprovalConfig
          .read(building.config.resolved)
          .map(_.settings)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.approvals"))))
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

  def promptDirectories(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, Live[Canonical.Directory]] =
    graph
      .node[Canonical.Directory](
        Plan.Name("agents.prompts"),
        Vector.empty,
        Vector(Plan.Key("histmersion.agents.prompts-dir"))
      )(building =>
        PromptConfig
          .directory(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.prompts-dir"))))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))

  def goalPlanningInputs(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, GoalPlanningWiring.Inputs] =
    for hot <- graph.node[GoalPlanning.Settings](
        Plan.Name("agents.goal-planning"),
        Vector.empty,
        Vector(
          Plan.Key("histmersion.agents.plan"),
          Plan.Key("histmersion.agents.step"),
          Plan.Key("histmersion.agents.providers"),
          Plan.Key("histmersion.agents.watchdog")
        )
      )(building =>
        GoalPlanningConfig
          .settings(building.config.resolved)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.plan"))))
      )(using Hot.Release.nothing, outbound)
    yield GoalPlanningWiring.Inputs(Live.of(graph, hot))

  def enrichmentInputs(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, EnrichmentWiring.Inputs] =
    for
      hot <- graph.node[EnrichSource.Settings](
        Plan.Name("agents.enrichment"),
        Vector.empty,
        Vector(
          Plan.Key("histmersion.agents.enrich"),
          Plan.Key("histmersion.agents.verify"),
          Plan.Key("histmersion.agents.step"),
          Plan.Key("histmersion.agents.providers"),
          Plan.Key("histmersion.agents.watchdog")
        )
      )(building =>
        (for
          steps <- StepConfig.limits(building.config.resolved)
          limit <- RunWatchdogConfig.providerLimit(building.config.resolved)
          settings <- EnrichmentConfig.settings(building.config.resolved, steps, limit)
        yield settings).left.map(_ =>
          NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.enrich")))
        )
      )(using Hot.Release.nothing, outbound)
      placeholder <- graph.node[Geocode.PlaceholderMin](
        Plan.Name("agents.enrich-places"),
        Vector.empty,
        Vector(Plan.Key("histmersion.places.geocode-placeholder-min"))
      )(building =>
        EnrichmentConfig
          .placeholder(building.config.resolved)
          .left
          .map(_ =>
            NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.places.geocode-placeholder-min")))
          )
      )(using Hot.Release.nothing, outbound)
    yield EnrichmentWiring.Inputs(Live.of(graph, hot), Live.of(graph, placeholder))

  def acquisitionInputs(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, AcquisitionWiring.Inputs] =
    for hot <- graph.node[AcquisitionSweep.Settings](
        Plan.Name("agents.acquisition-sweep"),
        Vector.empty,
        Vector(
          Plan.Key("histmersion.agents.scheduler"),
          Plan.Key("histmersion.agents.step"),
          Plan.Key("histmersion.agents.providers"),
          Plan.Key("histmersion.agents.watchdog")
        )
      ) { building =>
        (for
          steps <- StepConfig.limits(building.config.resolved)
          limit <- RunWatchdogConfig.providerLimit(building.config.resolved)
          settings <- AcquisitionWorkflowConfig.settings(building.config.resolved, steps, limit)
        yield settings).left.map(_ =>
          NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.scheduler")))
        )
      }(using Hot.Release.nothing, outbound)
    yield AcquisitionWiring.Inputs(Live.of(graph, hot))

  def researchWorkflowInputs(
      graph: Graph[Layers, Http^{}]
  )(using outbound: Http^): Either[Problems, ResearchWorkflowsWiring.Inputs] =
    for
      hot <- graph.node[InferFilter.Settings](
        Plan.Name("agents.infer-filter"),
        Vector.empty,
        Vector(
          Plan.Key("histmersion.agents.infer-filter"),
          Plan.Key("histmersion.agents.step"),
          Plan.Key("histmersion.agents.providers"),
          Plan.Key("histmersion.agents.watchdog")
        )
      )(building =>
        val root = building.config.resolved
        (for
          read <- InferFilterConfig.read(root)
          steps <- StepConfig.limits(root)
          limit <- RunWatchdogConfig.providerLimit(root)
        yield read.settings(steps, limit)).left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.infer-filter"))))
      )(using Hot.Release.nothing, outbound)
      review <- graph.node[ReviewArticle.Settings](
        Plan.Name("agents.review-article"),
        Vector.empty,
        Vector(
          Plan.Key("histmersion.agents.review"),
          Plan.Key("histmersion.agents.verify"),
          Plan.Key("histmersion.limits"),
          Plan.Key("histmersion.agents.step"),
          Plan.Key("histmersion.agents.providers"),
          Plan.Key("histmersion.agents.watchdog")
        )
      )(building =>
        val root = building.config.resolved
        (for
          steps <- StepConfig.limits(root)
          limit <- RunWatchdogConfig.providerLimit(root)
          read <- ReviewArticleConfig.read(root, steps, limit)
        yield read).left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.review"))))
      )(using Hot.Release.nothing, outbound)
      compile <- graph.node[CompileArticle.Settings](
        Plan.Name("agents.compile-article"),
        Vector.empty,
        Vector(
          Plan.Key("histmersion.agents.compile"),
          Plan.Key("histmersion.agents.verify"),
          Plan.Key("histmersion.limits"),
          Plan.Key("histmersion.agents.step"),
          Plan.Key("histmersion.agents.providers"),
          Plan.Key("histmersion.agents.watchdog")
        )
      )(building =>
        val root = building.config.resolved
        (for
          steps <- StepConfig.limits(root)
          limit <- RunWatchdogConfig.providerLimit(root)
          read <- CompileArticleConfig.read(root, steps, limit)
        yield read).left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.compile"))))
      )(using Hot.Release.nothing, outbound)
      propose <- graph.node[ProposeArticles.Settings](
        Plan.Name("agents.propose-articles"),
        Vector.empty,
        Vector(
          Plan.Key("histmersion.agents.seed"),
          Plan.Key("histmersion.agents.step"),
          Plan.Key("histmersion.agents.providers"),
          Plan.Key("histmersion.agents.watchdog")
        )
      )(building =>
        val root = building.config.resolved
        (for
          steps <- StepConfig.limits(root)
          limit <- RunWatchdogConfig.providerLimit(root)
          read <- ProposeArticlesConfig.read(root, steps, limit)
        yield read).left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.seed"))))
      )(using Hot.Release.nothing, outbound)
    yield ResearchWorkflowsWiring.Inputs(
      Live.of(graph, hot),
      Live.of(graph, review),
      Live.of(graph, compile),
      Live.of(graph, propose)
    )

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

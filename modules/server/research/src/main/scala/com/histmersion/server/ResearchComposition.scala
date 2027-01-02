package com.histmersion
package server

import api.automation.autopilot.AutopilotOperations
import api.automation.managers.HintAnswer
import api.catalogue.events.EventCataloguesOperations
import api.catalogue.events.EventsOperations
import api.catalogue.evidence.EvidenceOperations
import api.catalogue.maptiles.MapTilesOperations
import api.catalogue.places.PlacesOperations
import api.kernel.operation.{Catalogue, Command, Operation}
import api.library.acquisition.{BacklogOperations, SweepOperations}
import api.research.articles.ArticleOperations
import api.research.resolve.ResolveOperations
import config.automation.{GoalPlanningConfig, RunWatchdogConfig, StepConfig}
import config.library.{AcquisitionWorkflowConfig, EnrichmentConfig}
import config.research.{
  CompileArticleConfig,
  InferFilterConfig,
  ProposeArticlesConfig,
  ResearchConfig,
  ResearchManagersConfig,
  ReviewArticleConfig
}
import config.settings.Layers
import domain.automation.agents.{Engine, RunAdmission, RunOptionsParser}
import domain.automation.approvals.{ApprovalOpening, ApprovalSettlement, RunApprovalStore}
import domain.automation.autopilot.{
  AutopilotControllers,
  AutopilotDrain,
  AutopilotGoals,
  AutopilotHandlers,
  AutopilotUpkeep
}
import domain.automation.focus.FocusService
import domain.automation.goals.{GoalControllers, GoalPlanEffect, GoalPlanning, GoalsFile}
import domain.automation.managers.ManagerService
import domain.automation.managers.hints.{HintApproval, HintBook, HintPlanner, HintReading, HintRecorder, HintStorage}
import domain.automation.models.JsonAnswer
import domain.automation.subjects.Goal
import domain.automation.workflows.{ApprovalEffect, Housework, ManagerKindDefinition, ObjectiveProgress}
import domain.catalogue.events.{CatalogueStanding, Event, EventsControllers, EventsHandlers, GeometryCodec}
import domain.catalogue.evidence.{EvidenceControllers, EvidenceHandlers}
import domain.catalogue.gazetteer.Geocode
import domain.catalogue.maptiles.{MapTilesControllers, MapTilesHandlers}
import domain.catalogue.places.PlacesHandlers
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.SourceProposalEffect
import domain.library.acquisition.{SweepControllers, Sweeping, SweepRoutes}
import domain.library.formatting.MarkdownParser
import domain.library.managers.{
  BacklogControllers,
  BacklogRepair,
  BacklogRoutes,
  GoalSeeding,
  LibraryKinds,
  Seeding,
  WatchBacklog
}
import domain.library.stored.OaWorkDocument
import domain.library.workflows.{
  AcquisitionSweep,
  CurrencyCheck,
  CurrencyServices,
  CurrencyUpstream,
  EnrichSource,
  SourceObjectives,
  WorkflowStorage
}
import domain.media.assets.Asset
import domain.media.covers.{CoverChoice, OpenLibraryService, SourcePictures}
import domain.media.figures.IllustrationService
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
  ReviewControllers,
  VersionsControllers,
  WritingService
}
import domain.research.articles.{FilterEffect, PlanEffect}
import domain.research.articles.review.{LedgerService, ReviewService}
import domain.research.articles.stored.Yaml
import domain.research.data.ResearchData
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
import kernel.boundary.markdown.MarkdownHtml
import kernel.boundary.text.Show.shown
import operations.registry.{Handlers, OperationReference, Tool}
import server.views.{
  ArticleFilters,
  ArticleFormatWording,
  ArticlePages,
  ArticleRoutes,
  GoalLinkTitles,
  ResolveControllers,
  ResolveHandlers
}
import util.database.{Savepoints, SharedTransactor}
import util.http.Http
import util.nonempty.NonEmptyVector
import util.runtime.Response as StreamResponse
import util.runtime.{Graph, Hot, Live, Plan}
import util.settings.Setting

import hearth.kindlings.di.DI
import scribe.Logger
import sttp.shared.Identity
import sttp.tapir.server.ServerEndpoint
import sttp.tapir.server.netty.sync.NettySyncServerOptions

import java.time.Clock

import scala.caps.SharedCapability

final class ResearchComposition(
    val library: LibraryComposition,
    private val clock: Clock,
    private val mediaTransactions: SharedTransactor & Savepoints,
    val articleFollower: Article.Rename.Follower,
    val articles: ArticleService,
    val enrichment: Option[EnrichmentWiring.Inputs] = None,
    val ledgers: LedgerService,
    val research: ResearchConfig,
    val researchManagers: Option[ResearchManagersConfig] = None,
    val researchWorkflows: Option[ResearchWorkflowsWiring.Inputs] = None,
    private val acquisitionClock: Clock
) extends SharedCapability:
  export library.{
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
  private[server] def options: NettySyncServerOptions = library.options
  private[server] def admitted[Op[_, _]](
      catalogue: Catalogue[Op],
      handlers: Handlers[Op]^
  )(using transport: StreamResponse.Transport): Vector[ServerEndpoint[Any, Identity]] =
    library.admitted(catalogue, handlers)
  private[server] def servedWith(
      rest: Vector[ServerEndpoint[Any, Identity]],
      offered: Vector[Tool],
      pages: Vector[ServerEndpoint[Any, Identity]]
  ): Vector[ServerEndpoint[Any, Identity]] =
    library.servedWith(rest = rest, offered = offered, pages = pages)
  private[server] def endpoints(using
      transport: StreamResponse.Transport = StreamResponse.Transport.unavailable
  ): Vector[ServerEndpoint[Any, Identity]] =
    library.endpoints ++
      admitted[EventCataloguesOperations](EventCataloguesOperations, eventCatalogues) ++
      admitted[PlacesOperations](PlacesOperations, placesHandlers) ++
      admitted[EvidenceOperations](EvidenceOperations, evidenceHandlers) ++
      admitted[EventsOperations](EventsOperations, eventsHandlers) ++
      admitted[AutopilotOperations](AutopilotOperations, autopilotHandlers) ++
      admitted[ArticleOperations](ArticleOperations, articleHandlers) ++
      admitted[ResolveOperations](ResolveOperations, resolveHandlers) ++
      admitted[BacklogOperations](BacklogOperations, backlogHandlers) ++
      admitted[SweepOperations](SweepOperations, sweepHandlers) ++
      admitted[MapTilesOperations](MapTilesOperations, mapTilesHandlers)
  private[server] def tools: Vector[Tool] =
    library.tools ++
      registry.tools[PlacesOperations](PlacesOperations, Tool.Rendering.of(PlacesOperations)) ++
      registry.tools[EventsOperations](EventsOperations, eventRendering) ++
      registry.tools[EvidenceOperations](EvidenceOperations, Tool.Rendering.of(EvidenceOperations)) ++
      registry
        .tools[EventCataloguesOperations](EventCataloguesOperations, Tool.Rendering.of(EventCataloguesOperations)) ++
      registry.tools[AutopilotOperations](AutopilotOperations, Tool.Rendering.of(AutopilotOperations)) ++
      registry.tools[ArticleOperations](ArticleOperations, Tool.Rendering.of(ArticleOperations)) ++
      registry.tools[BacklogOperations](BacklogOperations, Tool.Rendering.of(BacklogOperations)) ++
      registry.tools[SweepOperations](SweepOperations, Tool.Rendering.of(SweepOperations))
  private[server] def references: Vector[OperationReference] =
    library.references ++
      registry.references(PlacesOperations) ++
      registry.references(EventsOperations) ++
      registry.references(EvidenceOperations) ++
      registry.references(EventCataloguesOperations) ++
      registry.references(AutopilotOperations) ++
      registry.references(ArticleOperations) ++
      registry.references(ResolveOperations) ++
      registry.references(BacklogOperations) ++
      registry.references(SweepOperations) ++
      registry.references(MapTilesOperations)
  lazy val listing: Command.Listing = Command.Listing(
    library.listing.commands ++
      registry.commands[PlacesOperations](PlacesOperations) ++
      registry.commands[EventsOperations](EventsOperations) ++
      registry.commands[EvidenceOperations](EvidenceOperations) ++
      registry.commands[EventCataloguesOperations](EventCataloguesOperations) ++
      registry.commands[AutopilotOperations](AutopilotOperations) ++
      registry.commands[ArticleOperations](ArticleOperations) ++
      registry.commands[ResolveOperations](ResolveOperations) ++
      registry.commands[BacklogOperations](BacklogOperations) ++
      registry.commands[SweepOperations](SweepOperations)
  )
  lazy val requirements: Operation.Requirements = Operation.Requirements(
    library.requirements.all ++ PlacesOperations.requirements ++ EventsOperations.requirements ++
      MapTilesOperations.requirements ++ EvidenceOperations.requirements ++ EventCataloguesOperations.requirements ++
      AutopilotOperations.requirements ++ ArticleOperations.requirements ++ ResolveOperations.requirements ++
      BacklogOperations.requirements ++ SweepOperations.requirements
  )
  private[server] def served(using
      transport: StreamResponse.Transport = StreamResponse.Transport.unavailable
  ): Vector[ServerEndpoint[Any, Identity]] =
    servedWith(rest = endpoints, offered = tools, pages = articleRoutes.endpoints.toVector)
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
  lazy val articleExports: ExportControllers = researchData.renderer
  lazy val articleFormatting: FormattingService =
    FormattingService(FormattingService.Site(articles, sources, MarkdownParser.tables, clock))
  lazy val articleFormattingControllers: FormattingControllers =
    FormattingControllers(articles, articleFormatting, ArticleFormatWording())
  lazy val articleHandlers: ArticlesHandlers = DI.wire[ArticlesHandlers]
  lazy val articleImports: ImportControllers = ImportControllers(articles, articleWriting, Yaml())
  lazy val articlePages: ArticlePages = ArticlePages(
    articles = articles,
    sources = sources,
    get = getControllers,
    reviews = reviewControllers,
    prose = MarkdownHtml.tables,
    resolver = doiResolver
  )
  lazy val articleRoutes: ArticleRoutes =
    ArticleRoutes(articlePages, authentication, authorizer, answers, webBuild, pageTheme)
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
  lazy val articlesControllers: ArticlesControllers = ArticlesControllers(articles, sources)
  lazy val auditControllers: AuditControllers = researchData.checks
  lazy val audits: AuditService = AuditService(
    AuditService.Site(articles, sources, citations, MarkdownParser.tables, research.articleSummaryChars, clock)
  )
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
  lazy val autopilotUpkeepWork: Option[AutopilotUpkeep] =
    (autopilotStore, autopilotUpkeep, managerStore) match
      case (Some(autopilot), Some(upkeep), Some(store)) =>
        Some(AutopilotUpkeep(store, goals, goalRecords, goalObjectives, autopilot, Live.fixed(upkeep)))
      case _ => None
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
  lazy val coverage: CoverageService =
    CoverageService(CoverageService.Site(articles, sources, search, citations, research.coverageSources))
  lazy val coverageControllers: CoverageControllers = CoverageControllers(articles, coverage, coverageNearby)
  lazy val coverageNearby: Coverage.Nearby =
    val controllers = eventControllers
    new Coverage.Nearby:
      def events(asked: Event.Lead.Nearby.Asked): Either[Problems, Vector[Event.Lead.Nearby]] =
        controllers.current.nearby(asked)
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
  lazy val deleteControllers: DeleteControllers = DeleteControllers(articleWriting)
  lazy val draftControllers: DraftControllers = DraftControllers(drafts, ArticleFormatWording())
  lazy val drafts: DraftService = DraftService(DraftService.Site(articles, sources, articleFormatting))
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
  lazy val eventCatalogues: EventCataloguesHandlers = EventCataloguesHandlers(eventControllers, authorizer)
  lazy val eventControllers: Live[EventsControllers] =
    val running = liveEvents
    val scope = placeScope
    val standing = CatalogueStanding(contributions, jobs, RegisteredCatalogues.described(plugins, pluginGuard))
    val citing = EventCitations(articles)
    val fixed = EventsControllers(events, scope, eventsLimits, GeometryCodec(), standing, citing)
    new Live[EventsControllers]:
      def current: EventsControllers = running match
        case Some(live) => live.current.controllers(scope, standing, citing)
        case None       => fixed
  lazy val eventRendering: Tool.Rendering[EventsOperations] =
    val controllers = eventControllers
    new Tool.Rendering[EventsOperations]:
      def markdown[I, O](declared: EventsOperations[I, O], asked: I, answer: O) =
        Some(controllers.current.markdown(declared, asked, answer))
  def eventsControllers: EventsControllers = eventControllers.current
  lazy val eventsHandlers: EventsHandlers =
    EventsHandlers(eventControllers, eventWrites, authorizer, pictureViews.events)
  lazy val evidenceControllers: EvidenceControllers =
    EvidenceControllers(attestations, eventLinks, eventControllers, eventsLimits)
  lazy val evidenceHandlers: EvidenceHandlers = EvidenceHandlers(evidenceControllers, authorizer)
  lazy val getControllers: GetControllers = GetControllers(articlesControllers, putControllers)
  lazy val goalLimits: GoalControllers.Limits = GoalControllers.Limits(
    page = GoalControllers.Limits.Size.lift.carried(searchLimits.page),
    most = GoalControllers.Limits.Size.lift.carried(searchLimits.most)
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
  lazy val goalTitles: GoalsFile.Titles = GoalLinkTitles(sources, articles)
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
  lazy val hintBook: Option[HintBook] = managerStore.map(store =>
    HintBook(store, approvals, managerKinds, ArticleFacets(articles, goals), HintStorage.approvals, mediaTransactions)
  )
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
  def illustrate(source: Asset.Source, mode: IllustrationService.Mode, creator: Creator)(using
      Granted.MediaWrite
  ): Either[Problems, IllustrationService.Selection] =
    illustrations.choose(source, mode, illustrationRules.current, creator, illustrationThumbnails)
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
  def libraryKindPorts(parking: Option[WatchBacklog]): LibraryKindPorts =
    LibraryKindPorts(sources, articles, subjects, runStorage.map(_.runs), managerStore, recheckSchedule, parking)
  lazy val libraryManagerKinds: Vector[ManagerKindDefinition] =
    val ports = libraryKindPorts(watchBacklog)
    LibraryKinds(ports, ports, ports, RunOptionsParser).kinds(watchSettings.map(Live.fixed))
  lazy val listControllers: ListControllers =
    ListControllers(listings, reviews, ArticleFilters(), searchLimits)
  lazy val listings: ListingService = ListingService(ListingService.Site(articles, search, subjects))
  lazy val managerKinds: Vector[ManagerKindDefinition] = libraryManagerKinds ++ researchManagerKinds
  lazy val mapTilesControllers: Live[MapTilesControllers] =
    val services = mapTiles
    val queries = eventControllers
    new Live[MapTilesControllers]:
      def current: MapTilesControllers = MapTilesControllers(services.current, queries.current)
  lazy val mapTilesHandlers: MapTilesHandlers = MapTilesHandlers(mapTilesControllers, authorizer)
  lazy val patchControllers: PatchControllers = PatchControllers(articlesControllers, articleWriting, putControllers)
  lazy val placesHandlers: PlacesHandlers = PlacesHandlers(placesControllers, authorizer, pictureViews.places)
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
  lazy val putControllers: PutControllers =
    PutControllers(articlesControllers, articleWriting, articleFormattingControllers, coverage, coverageNearby)
  lazy val renameControllers: RenameControllers = RenameControllers(articleWriting)
  lazy val researchAgentTools: ResearchAgentTools =
    ResearchAgentTools(getControllers, draftControllers, coverageControllers, toolResultCaps)
  def agentRegistryWith(compileArticleWorkflow: Option[CompileArticle]): AgentRegistry^ = AgentRegistry(
    libraryAgentTools,
    researchAgentTools,
    approvalEffects,
    workflowDefinitions = currencyWorkflow.toVector.map(_ => CurrencyCheck.definition) ++
      goalWorkflow.toVector.map(_ => GoalPlanning.definition) ++ enrichWorkflow.toVector.map(_ =>
        EnrichSource.definition
      ) ++ acquisitionWorkflow.toVector.map(_ => AcquisitionSweep.definition) ++
      inferFilterWorkflow.toVector.map(_ => InferFilter.definition) ++
      reviewArticleWorkflow.toVector.map(_ => ReviewArticle.definition) ++
      Vector(CompileArticle.definition).filter(_ => compileArticleWorkflow.isDefined) ++
      proposeArticlesWorkflow.toVector.map(_ => ProposeArticles.definition) ++
      hintWorkflow.toVector.map(_ => HintReading.definition),
    programs = currencyWorkflow.toVector ++ goalWorkflow.toVector ++ enrichWorkflow.toVector ++
      acquisitionWorkflow.toVector ++ inferFilterWorkflow.toVector ++ reviewArticleWorkflow.toVector ++
      compileArticleWorkflow.toVector ++ proposeArticlesWorkflow.toVector ++ hintWorkflow.toVector,
    objectives = goalObjectives,
    managerKinds = managerKinds
  )
  lazy val researchData: ResearchData = ResearchData(articles, audits, coverage, Yaml(), ArticleFormatWording())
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
  lazy val resolveControllers: ResolveControllers = ResolveControllers(sources, articles)
  lazy val resolveHandlers: ResolveHandlers = DI.wire[ResolveHandlers]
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
  lazy val reviewControllers: ReviewControllers = ReviewControllers(reviews)
  lazy val reviews: ReviewService = ReviewService(ReviewService.Site(articles, ledgers, subjects))
  lazy val runAdmission: RunAdmission =
    RunAdmission(
      ServerRunTargets(sources, articles, goals, managerStore),
      modelChoice match
        case Some(choice) => choice.selection
        case None         => RunAdmission.Models.unchecked
      ,
      RunOptionsParser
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
  lazy val runDrain: Engine.Drain = autopilotStore match
    case Some(autopilot) => AutopilotDrain(autopilot)
    case None            => Engine.Drain.never
  lazy val seedingParts: Option[(WatchBacklog, ManagerService, FocusService, Live[Seeding.Settings])] =
    (watchBacklog, managerStore, focusStore, seedSettings) match
      case (Some(backlog), Some(store), Some(focus), Some(settings)) => Some((backlog, store, focus, settings))
      case _                                                         => None
  def seedingWork(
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
  lazy val sweepHandlers: SweepRoutes = SweepRoutes(SweepControllers(sweeping), authorizer)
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
  lazy val versionsControllers: VersionsControllers = VersionsControllers(articles, research.articleVersions)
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

object ResearchComposition:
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

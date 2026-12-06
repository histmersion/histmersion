package com.histmersion.server

import com.histmersion.api.catalogue.gazetteer.GazetteerOperations
import com.histmersion.api.catalogue.periods.PeriodsOperations
import com.histmersion.api.catalogue.places.PlacesOperations
import com.histmersion.api.jobs.JobsOperations
import com.histmersion.api.kernel.BuildId
import com.histmersion.api.kernel.operation.{Command, Operation}
import sttp.model.Header
import sttp.tapir.model.ServerRequest
import sttp.tapir.server.interceptor.{RequestInterceptor, RequestResult}
import sttp.tapir.server.interceptor.RequestInterceptor.RequestResultTransform
import com.histmersion.api.library.acquisition.AcquisitionOperations
import com.histmersion.api.personal.PersonalOperations
import com.histmersion.domain.library.acquisition.{
  AcquisitionControllers,
  AcquisitionHandlers,
  Attempt,
  AttemptService,
  CandidateService,
  Verdict,
  WorklistService
}
import com.histmersion.config.library.{AcquisitionConfig, CandidateLimitsConfig}
import com.histmersion.api.settings.SettingsOperations
import com.histmersion.api.settings.instance.{About, Info, InstanceOperations, UiConfig}
import com.histmersion.config.settings.Ui
import com.histmersion.domain.catalogue.gazetteer.{CatalogueJobs, Gazetteer, GazetteerControllers, GazetteerService}
import com.histmersion.domain.catalogue.gazetteer.handlers.GazetteerHandlers
import com.histmersion.domain.catalogue.periods.{
  PeriodoDataset,
  PeriodsControllers,
  PeriodService,
  PeriodsHandlers,
  PeriodsSources
}
import com.histmersion.domain.catalogue.places.{PlacesControllers, PlaceService, PlacesHandlers}
import com.histmersion.domain.kernel.paging.Paging
import com.histmersion.domain.personal.{BookmarkService, MarksControllers, MarksHandlers, NoteService}
import com.histmersion.operations.grant.Authorizer
import com.histmersion.kernel.boundary.text.Show.shown
import com.histmersion.operations.registry.{Mcp, Registry, Tool}
import com.histmersion.util.database.Schema
import com.histmersion.util.http.Http
import com.histmersion.util.jobs.{JobsControllers, JobService, JobsHandlers}
import java.time.Clock
import com.histmersion.config.personal.PersonalConfig
import com.histmersion.config.settings.{Layers, McpConfig}
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.runtime.{Graph, Hot, Live, Plan}
import com.histmersion.domain.library.acquisition.UpstreamQuotaService
import com.histmersion.plugin.api.UpstreamBudget
import com.histmersion.util.plugins.{FetchChain, PluginSet}
import com.histmersion.util.plugins.guard.{Guarded, HostDownload, PluginLog}
import com.histmersion.util.settings.Setting
import com.histmersion.util.settings.instance.{InstanceControllers, InstanceHandlers}
import com.histmersion.util.settings.{
  Access,
  Restarter,
  Roles,
  SettingsControllers,
  SettingsHandlers,
  SettingsService,
  SettingsSource
}
import com.histmersion.api.kernel.time.Year
import hearth.kindlings.di.DI
import sttp.shared.Identity
import sttp.tapir.AnyEndpoint
import sttp.tapir.server.ServerEndpoint
import sttp.tapir.server.netty.sync.NettySyncServerOptions

final class Composition(
    val settings: SettingsSource,
    val access: Access,
    val roles: Roles,
    val info: Info,
    val build: About.Build,
    val schema: Schema.Version,
    val jobs: JobService,
    val ui: Ui,
    val webBuild: BuildId,
    val sessions: SessionKey,
    val bookmarks: BookmarkService,
    val notes: NoteService,
    val periods: PeriodService,
    val periodsSources: PeriodsSources,
    val periodsBounds: PeriodoDataset.Bounds,
    val places: PlaceService,
    val placesLimits: PlacesControllers.Limits,
    val gazetteer: GazetteerService,
    val gazetteerFiles: Gazetteer.Files^,
    val gazetteerLimits: GazetteerControllers.Limits,
    val gazetteerSettings: CatalogueJobs.Settings,
    val clock: Clock,
    val listLimit: Live[Paging.Size],
    val mcpLimits: Live[Mcp.Limits],
    val reloading: Reloading^,
    val restarter: Restarter,
    val plugins: Live[PluginSet],
    val upstreamQuotas: UpstreamQuotaService,
    val upstreamBudgets: UpstreamBudget.Lender,
    val worklist: WorklistService,
    val candidates: CandidateService,
    val attempts: AttemptService,
    val acquisitionClock: Clock,
    val verdictSettings: Live[Verdict.Settings],
    val acquisitionGeneration: Live[Option[Attempt.Generation]],
    val candidateLimits: Live[CandidateService.Limits]
):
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
    docsUrl = UiConfig.Docs.lift.rewrapped(ui.docsUrl),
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
  lazy val authentication: ServerAuthentication = DI.wire[ServerAuthentication]
  lazy val answers: ServerAnswers = DI.wire[ServerAnswers]
  lazy val registry: Registry = DI.wire[Registry]
  lazy val listing: Command.Listing = Command.Listing(
    registry.commands[InstanceOperations](InstanceOperations) ++
      registry.commands[SettingsOperations](SettingsOperations) ++
      registry.commands[PersonalOperations](PersonalOperations) ++
      registry.commands[PeriodsOperations](PeriodsOperations) ++
      registry.commands[PlacesOperations](PlacesOperations) ++
      registry.commands[GazetteerOperations](GazetteerOperations) ++
      registry.commands[JobsOperations](JobsOperations) ++
      registry.commands[AcquisitionOperations](AcquisitionOperations)
  )
  lazy val requirements: Operation.Requirements = Operation.Requirements(
    InstanceOperations.requirements ++ SettingsOperations.requirements ++ PersonalOperations.requirements ++
      PeriodsOperations.requirements ++
      PlacesOperations.requirements ++
      GazetteerOperations.requirements ++
      JobsOperations.requirements ++
      AcquisitionOperations.requirements
  )
  lazy val settingsService: SettingsService^{reloading} = SettingsService(settings, reloading, restarter)
  lazy val settingsControllers: SettingsControllers^{reloading} = SettingsControllers(settingsService, answers)
  lazy val settingsHandlers: SettingsHandlers^{reloading} = SettingsHandlers(settingsControllers, authorizer)
  lazy val instanceControllers: InstanceControllers = DI.wire[InstanceControllers]
  lazy val instanceHandlers: InstanceHandlers = DI.wire[InstanceHandlers]
  lazy val marksControllers: MarksControllers = DI.wire[MarksControllers]
  lazy val marksHandlers: MarksHandlers = DI.wire[MarksHandlers]
  lazy val periodsControllers: PeriodsControllers = PeriodsControllers(periods, periodsSources, periodsBounds)
  lazy val periodsHandlers: PeriodsHandlers = PeriodsHandlers(periodsControllers, authorizer)
  lazy val placesControllers: PlacesControllers = PlacesControllers(places, placesLimits)
  lazy val placesHandlers: PlacesHandlers = PlacesHandlers(placesControllers, authorizer)
  lazy val jobsControllers: JobsControllers = new JobsControllers(jobs)
  lazy val jobsHandlers: JobsHandlers = new JobsHandlers(jobsControllers, authorizer)
  lazy val runner: CatalogueJobs^{gazetteerFiles} = new CatalogueJobs(
    jobs = jobs,
    gazetteer = gazetteer,
    files = gazetteerFiles,
    periods = periods,
    periodSources = periodsSources,
    bounds = periodsBounds,
    clock = clock,
    settings = gazetteerSettings
  )
  lazy val gazetteerControllers: GazetteerControllers^{gazetteerFiles} =
    new GazetteerControllers(gazetteer, gazetteerFiles, jobs, runner, gazetteerLimits)
  lazy val gazetteerHandlers: GazetteerHandlers^{gazetteerControllers} =
    new GazetteerHandlers(gazetteerControllers, authorizer)

  lazy val acquisitionControllers: AcquisitionControllers =
    AcquisitionControllers(
      worklist,
      candidates,
      attempts,
      acquisitionClock,
      verdictSettings,
      acquisitionGeneration,
      candidateLimits
    )
  lazy val acquisitionHandlers: AcquisitionHandlers = AcquisitionHandlers(acquisitionControllers, authorizer)

  def options: NettySyncServerOptions =
    NettySyncServerOptions.customiseInterceptors
      .decodeFailureHandler(registry.decodeFailures)
      .prependInterceptor(Composition.stamped(webBuild))
      .options

  def documented: Vector[AnyEndpoint] =
    registry.documented[InstanceOperations](InstanceOperations) ++
      registry.documented[SettingsOperations](SettingsOperations) ++
      registry.documented[PersonalOperations](PersonalOperations) ++
      registry.documented[PeriodsOperations](PeriodsOperations) ++
      registry.documented[PlacesOperations](PlacesOperations) ++
      registry.documented[GazetteerOperations](GazetteerOperations) ++
      registry.documented[JobsOperations](JobsOperations) ++
      registry.documented[AcquisitionOperations](AcquisitionOperations)

  def endpoints: Vector[ServerEndpoint[Any, Identity]] =
    registry.rest[InstanceOperations](InstanceOperations, instanceHandlers) ++
      registry.rest[SettingsOperations](SettingsOperations, settingsHandlers) ++
      registry.rest[PersonalOperations](PersonalOperations, marksHandlers) ++
      registry.rest[PeriodsOperations](PeriodsOperations, periodsHandlers) ++
      registry.rest[GazetteerOperations](GazetteerOperations, gazetteerHandlers) ++
      registry.rest[PlacesOperations](PlacesOperations, placesHandlers) ++
      registry.rest[JobsOperations](JobsOperations, jobsHandlers) ++
      registry.rest[AcquisitionOperations](AcquisitionOperations, acquisitionHandlers)

  def tools: Vector[Tool] =
    registry.tools[InstanceOperations](InstanceOperations, Tool.Rendering.of(InstanceOperations)) ++
      registry.tools[SettingsOperations](SettingsOperations, Tool.Rendering.of(SettingsOperations)) ++
      registry.tools[PersonalOperations](PersonalOperations, Tool.Rendering.of(PersonalOperations)) ++
      registry.tools[PeriodsOperations](PeriodsOperations, Tool.Rendering.of(PeriodsOperations)) ++
      registry.tools[PlacesOperations](PlacesOperations, Tool.Rendering.of(PlacesOperations)) ++
      registry.tools[GazetteerOperations](GazetteerOperations, Tool.Rendering.of(GazetteerOperations)) ++
      registry.tools[JobsOperations](JobsOperations, Tool.Rendering.of(JobsOperations)) ++
      registry.tools[AcquisitionOperations](AcquisitionOperations, Tool.Rendering.of(AcquisitionOperations))

  def served: Vector[ServerEndpoint[Any, Identity]] =
    val rest = endpoints
    rest :+ registry.mcp(
      tools,
      rest,
      Mcp.About(name = info.name.shown, version = info.version.shown, path = Vector("mcp")),
      () => mcpLimits.current
    )

object Composition:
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
    graph
      .node[Paging.Size](Plan.Name("personal.list-limit"), Vector.empty, Vector(Plan.Key("histmersion.personal")))(
        building =>
          PersonalConfig
            .settings(building.config.resolved)
            .map(_.listLimit)
            .left
            .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.personal.list-limit"))))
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

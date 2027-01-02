package com.histmersion
package server

import api.basemap.BasemapOperations
import api.data.credits.CreditOperations
import api.kernel.BuildId
import api.kernel.operation.{Catalogue, Command, Operation}
import api.log.LogOperations
import api.settings.SettingsOperations
import api.settings.instance.{About, Info, UiConfig}
import config.settings.Ui
import domain.kernel.contribution.PluginContribution
import domain.kernel.entity.{Id, IdSource}
import domain.kernel.paging.Paging
import operations.grant.Authorizer
import operations.registry.{Admission, Answers, Handlers, OperationReference, Registry, Tool}
import kernel.boundary.text.Show.shown
import plugin.api.{Registry as PluginRegistry, UpstreamBudget}
import util.basemap.{BasemapControllers, BasemapJobs, BasemapService}
import util.basemap.handlers.BasemapHandlers
import util.data.credits.{CreditControllers, Credits}
import util.data.credits.handlers.CreditHandlers
import util.data.storage.{StorageCache, StorageReport, StorageReports}
import util.database.PhysicalStats
import util.database.Schema
import util.http.Http
import util.identity.Origin
import util.jobs.{Job, JobService}
import util.log.{LogControllers, LogHandlers}
import util.ocr.ConverterSupervisor
import util.plugins.{FetchChain, KnownContributions, PluginSet, RelinkRecord}
import util.plugins.guard.{Guarded, HostDownload, PluginLog}
import util.runtime.Response as StreamResponse
import util.settings.{
  Restarter,
  Roles,
  SettingsControllers,
  SettingsHandlers,
  SettingsService,
  SettingsSource,
  SystemRoles
}
import util.storage.Root

import hearth.kindlings.di.DI
import io.scalaland.chimney.dsl.*
import sttp.model.Header
import sttp.shared.Identity
import sttp.tapir.model.ServerRequest
import sttp.tapir.server.ServerEndpoint
import sttp.tapir.server.interceptor.{RequestInterceptor, RequestResult}
import sttp.tapir.server.interceptor.RequestInterceptor.RequestResultTransform
import sttp.tapir.server.netty.sync.NettySyncServerOptions

import java.time.Clock

import scala.caps.SharedCapability

import config.data.StorageBudgetsConfig
import config.settings.{Layers, McpConfig}
import config.storage.StorageConfig
import domain.kernel.problem.Problems
import operations.registry.Mcp
import util.data.storage.StorageBudgets
import util.nonempty.NonEmptyVector
import util.runtime.{Graph, Hot, Live, Plan}
import util.settings.Setting
import util.storage.inspection.Measurement

final class UtilComposition(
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
    val basemap: BasemapService,
    val basemapSite: BasemapService.Site,
    val credits: Credits,
    val storageReports: StorageReports,
    val relinkRecord: RelinkRecord^,
    val storageBudgets: Live[StorageBudgets],
    val physicalStats: PhysicalStats,
    private val clock: Clock,
    val listLimit: Live[Paging.Size],
    val jobLimits: Job.Limits,
    val mcpLimits: Live[Mcp.Limits],
    val corpus: Option[Root],
    val agentHomes: Root,
    val reloading: Reloading^,
    val restarter: Restarter,
    val plugins: Live[PluginSet],
    val pluginHttp: Http^,
    val pluginGuard: Guarded,
    val upstreamBudgets: UpstreamBudget.Lender,
    val ids: IdSource,
    val origin: Id[Origin],
    val log: ServerLog,
    val answers: Answers,
    val requestAdmission: Admission,
    val converterSupervisor: ConverterSupervisor = ConverterSupervisor.none,
    val converterHealth: ConverterSupervisor.Latest = ConverterSupervisor.Latest(),
    val fetchOrder: Live[Vector[PluginRegistry.Id]] = Live.fixed(Vector.empty),
    val runGraph: Option[Graph[Layers, Http^{}]] = None,
    val pageTheme: Live[PageTheme] = Live.fixed(PageTheme.System)
) extends SharedCapability:
  def fetchChain(
      guarded: Guarded,
      sink: PluginLog.Sink,
      download: HostDownload^,
      generation: PluginSet
  ): FetchChain^{download, upstreamBudgets} =
    FetchChain(guarded, sink, download, upstreamBudgets, generation.registered.toSet)
  lazy val page: UiConfig = ui
    .into[UiConfig]
    .withFieldConst(_.keyRequired, UiConfig.KeyRequired(literal = true))
    .withFieldConst(_.setupDue, UiConfig.SetupDue(literal = false))
    .withFieldConst(_.buildId, webBuild)
    .withFieldConst(_.mapLanguage, UiConfig.MapLanguage.lift.carried(basemapSite.language))
    .withFieldConst(_.agentsEnabled, UiConfig.AgentsEnabled(literal = false))
    .transform
  lazy val policy: ServerPolicy = DI.wire[ServerPolicy]
  lazy val authorizer: Authorizer = DI.wire[Authorizer]
  lazy val registry: Registry = Registry(authentication, authorizer, log.answers(answers))
  lazy val contributions: PluginContribution.Directory = contribution =>
    plugins.current.directory(KnownContributions.firstParty).standing(contribution)
  lazy val settingsService: SettingsService = SettingsService(settings, reloading, restarter)
  lazy val settingsControllers: SettingsControllers = SettingsControllers(settingsService, answers)
  lazy val settingsHandlers: SettingsHandlers = SettingsHandlers(settingsControllers, authorizer)
  lazy val creditControllers: CreditControllers = DI.wire[CreditControllers]
  lazy val creditHandlers: CreditHandlers = DI.wire[CreditHandlers]
  lazy val storageCache: StorageCache[StorageReport] = StorageCache(
    new Live[StorageCache.Settings]:
      def current: StorageCache.Settings = storageBudgets.current.cache
    ,
    clock
  )
  lazy val basemapRunner: BasemapJobs = new BasemapJobs(basemap, jobs)
  lazy val basemapControllers: BasemapControllers =
    new BasemapControllers(basemap, jobs, basemapRunner, basemapSite)
  lazy val basemapHandlers: BasemapHandlers = new BasemapHandlers(basemapControllers, authorizer)
  lazy val logControllers: LogControllers = LogControllers(log.service, clock, log.pages)
  lazy val logHandlers: LogHandlers = LogHandlers(logControllers, authorizer)

  private[server] def admitted[Op[_, _]](
      catalogue: Catalogue[Op],
      handlers: Handlers[Op]^
  )(using transport: StreamResponse.Transport): Vector[ServerEndpoint[Any, Identity]] =
    registry.rest(catalogue, Handlers.admitted(catalogue, handlers, requestAdmission), transport)

  private[server] def servedWith(
      rest: Vector[ServerEndpoint[Any, Identity]],
      offered: Vector[Tool],
      pages: Vector[ServerEndpoint[Any, Identity]]
  ): Vector[ServerEndpoint[Any, Identity]] =
    val routed: Vector[ServerEndpoint[Any, Identity]] = RouteShape.specificFirst(rest)
    (routed :+ registry.mcp(
      offered,
      routed,
      Mcp.About(name = info.name.shown, version = info.version.shown, path = Vector("mcp")),
      () => mcpLimits.current
    )) ++ pages :+ ApiFallback.route

  private[server] def endpoints(using
      transport: StreamResponse.Transport = StreamResponse.Transport.unavailable
  ): Vector[ServerEndpoint[Any, Identity]] =
    admitted[SettingsOperations](SettingsOperations, settingsHandlers) ++
      admitted[CreditOperations](CreditOperations, creditHandlers) ++
      admitted[BasemapOperations](BasemapOperations, basemapHandlers) ++
      admitted[LogOperations](LogOperations, logHandlers)

  private[server] def tools: Vector[Tool] =
    registry.tools[SettingsOperations](SettingsOperations, Tool.Rendering.of(SettingsOperations)) ++
      registry.tools[CreditOperations](CreditOperations, Tool.Rendering.of(CreditOperations)) ++
      registry.tools[LogOperations](LogOperations, Tool.Rendering.of(LogOperations))

  private[server] def references: Vector[OperationReference] =
    registry.references(SettingsOperations) ++
      registry.references(CreditOperations) ++
      registry.references(BasemapOperations) ++
      registry.references(LogOperations)

  lazy val listing: Command.Listing = Command.Listing(
    registry.commands[SettingsOperations](SettingsOperations) ++
      registry.commands[CreditOperations](CreditOperations) ++
      registry.commands[BasemapOperations](BasemapOperations) ++
      registry.commands[LogOperations](LogOperations)
  )

  lazy val requirements: Operation.Requirements = Operation.Requirements(
    SettingsOperations.requirements ++ CreditOperations.requirements ++ BasemapOperations.requirements ++
      LogOperations.requirements
  )

  private[server] def served(using
      transport: StreamResponse.Transport = StreamResponse.Transport.unavailable
  ): Vector[ServerEndpoint[Any, Identity]] =
    servedWith(rest = endpoints, offered = tools, pages = Vector.empty)

  private[server] def options: NettySyncServerOptions =
    NettySyncServerOptions.customiseInterceptors
      .decodeFailureHandler(registry.decodeFailures)
      .prependInterceptor(UtilComposition.stamped(webBuild))
      .prependInterceptor(UtilComposition.contained)
      .prependInterceptor(log.requests)
      .options

object UtilComposition:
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

  def pageTheme(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[PageTheme]] =
    graph
      .node[PageTheme](Plan.Name("ui.theme"), Vector.empty, Vector(Plan.Key("histmersion.ui.theme")))(building =>
        Ui.of(building.config.resolved).map(ui => PageTheme.of(ui.theme)).left.map(NonEmptyVector.one(_))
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

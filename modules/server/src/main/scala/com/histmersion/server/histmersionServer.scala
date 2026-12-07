package com.histmersion.server

import com.histmersion.api.catalogue.periods.PeriodsOperations
import com.histmersion.api.kernel.BuildId
import com.histmersion.api.settings.instance.{About, Info}
import com.histmersion.config.basemap.BasemapConfig
import com.histmersion.config.catalogue.{PeriodsConfig, PlacesConfig}
import com.histmersion.config.database.DatabaseConfig
import com.histmersion.config.http.HttpConfig
import com.histmersion.config.plugins.PluginHostConfig
import com.histmersion.config.settings.{
  AccessConfig,
  LayeredSettings,
  Layers,
  ReferenceConf,
  ReloadConfig,
  RolesConfig,
  Ui
}
import com.histmersion.domain.catalogue.gazetteer.{
  CatalogueJobs,
  Gazetteer,
  GazetteerControllers,
  GazetteerService,
  Geocode,
  PostgresGazetteerRepository
}
import com.histmersion.domain.catalogue.periods.{
  PeriodoDataset,
  PeriodService,
  PeriodsSources,
  PostgresPeriodRepository
}
import com.histmersion.domain.catalogue.places.{
  PlacesControllers,
  PlaceService,
  PostgresPlaceRepository,
  PostgresPlaceSourceReferrer,
  Referrers
}
import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.personal.{
  BookmarkService,
  NoteService,
  PostgresBookmarkRepository,
  PostgresNoteRepository,
  Referables
}
import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import com.histmersion.operations.registry.Undecodable
import com.histmersion.util.database.{Database, Instance}
import com.histmersion.util.basemap.{Basemap, BasemapService, HttpBasemapFetch}
import com.histmersion.util.http.{Http, Request, Url}
import com.histmersion.util.plugins.Grants
import com.histmersion.util.identity.{Ids, OriginService, PostgresOriginRepository}
import com.histmersion.util.jobs.{JobService, PostgresJobRepository}
import com.histmersion.util.runtime.{Graph, Scope}
import com.histmersion.util.settings.{Page, Reload}
import com.histmersion.util.storage.{Files, Key, Location, Root, Watcher}
import com.histmersion.operations.grant.Grant
import com.histmersion.domain.kernel.principal.Principal
import hearth.kindlings.sconfigderivation.ConfigReader
import java.security.SecureRandom
import java.time.Clock
import org.ekrich.config.ConfigValueFactory
import scala.jdk.CollectionConverters.*
import scribe.Logger
import sttp.tapir.{Codec, CodecFormat, DecodeResult}
import sttp.tapir.server.netty.NettyConfig
import sttp.tapir.server.netty.sync.NettySyncServer

@main def histmersionServer(arguments: String*): Unit =
  val loader = classOf[Composition].getClassLoader
  val stream = loader.getResourceAsStream("reference.conf")
  val reference =
    try String(stream.readAllBytes(), "UTF-8")
    finally stream.close()
  val indexStream = loader.getResourceAsStream(WebPage.indexResource)
  val index =
    try String(indexStream.readAllBytes(), "UTF-8")
    finally indexStream.close()
  val built = Option(loader.getResourceAsStream(WebPage.buildResource)).flatMap { buildStream =>
    try BuildId.read(String(buildStream.readAllBytes(), "UTF-8").trim)
    finally buildStream.close()
  }

  def selfCheck(): Unit =
    val catalogue = ReferenceConf.of(reference).catalogue
    Logger.root.info(
      s"hello from the capture-checked native server: reference.conf read, ${catalogue.settings.size.toString} settings"
    )

  def serve(): ServerExit =
    def document(raw: String): Either[Problems, PeriodsOperations.DatasetBody] =
      summon[Codec[String, PeriodsOperations.DatasetBody, CodecFormat.TextPlain]].decode(raw) match
        case DecodeResult.Value(body)      => Right(body)
        case failure: DecodeResult.Failure =>
          Left(
            Undecodable.Failure
              .of(failure, None)
              .map(cause => Undecodable(Undecodable.Input("body"), cause))
          )
    def fetch(http: Http)(url: Url): Either[Problems, PeriodsOperations.DatasetBody] =
      http.send(Request.get(url)).flatMap(response => document(response.body.text))
    val environment = System.getenv().asScala.toMap
    val configDirectory = environment
      .get("HISTMERSION_CONFIG_DIR")
      .getOrElse(s"${System.getProperty("user.home")}/.config/histmersion")
    val clock = Clock.systemUTC()
    val started = for
      root <- ConfigReader[Root].from(ConfigValueFactory.fromAnyRef(configDirectory)).left.map(_.toString)
      stored = StoredSettingsFile(root)
      written <- stored.read.left.map(_.toString)
      included <- LayeredSettings.included(written, stored).left.map(_.toString)
      userFile = Layers.UserFile.of(Some(s"$configDirectory/histmersion.conf"), written, included)
      layers <- Layers.of(reference, userFile, environment).left.map(_.toString)
      database <- DatabaseConfig.settings(layers.resolved).left.map(_.toString)
      access <- AccessConfig.access(layers.resolved).left.map(_.toString)
      catalogue = ReferenceConf.of(reference).catalogue
      roles <- RolesConfig.roles(layers, catalogue, ServerPolicy.known).left.map(_.toString)
      ui <- Ui.of(layers.resolved).left.map(_.toString)
      source <- ConfigReader[About.Build.Source]
        .from(layers.resolved.getValue("histmersion.server.source-url"))
        .left
        .map(_.toString)
      reload <- ReloadConfig.settings(layers.resolved).left.map(_.toString)
      periodsConf <- PeriodsConfig.settings(layers.resolved).left.map(_.toString)
      basemapConf <- BasemapConfig.settings(layers.resolved).left.map(_.toString)
      placesConf <- PlacesConfig.settings(layers.resolved).left.map(_.toString)
      maxPage <- ConfigReader[PlacesControllers.Limits.MaxPage]
        .from(layers.resolved.getValue("histmersion.limits.max-page"))
        .left
        .map(_.toString)
      dataRoot <- ConfigReader[Root].from(layers.resolved.getValue("histmersion.init.data-dir")).left.map(_.toString)
      restartCode <- ConfigReader[ServerExit.Code]
        .from(layers.resolved.getValue("histmersion.server.restart-exit-code"))
        .left
        .map(_.toString)
      graph = Graph[Layers, Http^{}](layers, clock)
      build <- built.toRight(s"the web page's build id (${WebPage.buildResource}) is missing or no build id")
      client <- HttpConfig.settings(layers.resolved).left.map(_.toString)
      pluginHost <- PluginHostConfig.settings(layers.resolved).left.map(_.toString)
    yield Database.open(database, Instance.Holder("histmersion-server")) { opened =>
      opened.holding {
        opened
          .migrate()
          .flatMap(schema =>
            OriginService(opened.transactor, PostgresOriginRepository()).here().map(origin => (schema, origin))
          ) match
          case Left(problems) =>
            Logger.root.error(s"the database could not be migrated or names no origin: ${problems.toString}")
            ServerExit.Failed
          case Right((schema, origin)) =>
            val held = summon[Database.Held]
            Scope.supervised {
              Http.open(client) {
                val hot =
                  for
                    listLimit <- Composition.listLimit(graph)
                    mcpLimits <- Composition.mcpLimits(graph)
                    plugins <- PluginBoot(loader, pluginHost, environment, clock).node(graph)
                  yield (listLimit, mcpLimits, plugins)
                hot match
                  case Left(problems) =>
                    Logger.root.error(s"the hot settings could not be built: ${problems.toString}")
                    ServerExit.Failed
                  case Right((listLimit, mcpLimits, _)) =>
                    GazetteerMounts.of(
                      environment,
                      System.getProperty("user.home"),
                      dataRoot,
                      layers.resolved.getString("histmersion.init.data-dir"),
                      placesConf
                    ) match
                      case Left(problems) =>
                        Logger.root.error(s"the gazetteer's folders cannot be mounted: ${problems.toString}")
                        ServerExit.Failed
                      case Right(gazetteerFiles) => {
                        BasemapMounts.of(environment, System.getProperty("user.home"), basemapConf) match
                          case Left(problems) =>
                            Logger.root.error(s"the basemap's cache dir cannot be mounted: ${problems.toString}")
                            ServerExit.Failed
                          case Right(basemapStore) => {
                            val basemapDir =
                              BasemapMounts.dirOf(environment, System.getProperty("user.home"), basemapConf)
                            val basemapGrants = Grants(
                              hosts = basemapConf.fetchHosts.map(host => Url.Host.lift.carried(host)),
                              roots = Vector.empty,
                              tools = Vector.empty,
                              extensions = Vector.empty
                            )
                            val basemapSite = BasemapService.Site(
                              dir = Basemap.Status.Dir.lift.carried(ServerText.lifted(basemapDir)),
                              bbox = Basemap.Status.Bbox.lift.carried(basemapConf.bbox),
                              fetchCommand = Basemap.Status.FetchCommand.lift.carried(
                                ServerText.lifted("histmersion basemap fetch")
                              ),
                              mapMaxZoom = Basemap.Status.MapMaxZoom.lift.carried(basemapConf.mapMaxZoom),
                              tileCacheSeconds =
                                BasemapService.TileCacheSeconds.lift.carried(basemapConf.tileCacheSeconds),
                              sources = Vector(
                                BasemapService.LayerSource(
                                  Basemap.Layer.Vector,
                                  basemapConf.vector.url,
                                  Basemap.Text.lift.carried(basemapConf.vector.attribution)
                                ),
                                BasemapService.LayerSource(
                                  Basemap.Layer.Terrain,
                                  basemapConf.terrain.url,
                                  Basemap.Text.lift.carried(basemapConf.terrain.attribution)
                                ),
                                BasemapService.LayerSource(
                                  Basemap.Layer.Labels,
                                  basemapConf.labels.url,
                                  Basemap.Text.lift.carried(basemapConf.labels.attribution)
                                ),
                                BasemapService.LayerSource(
                                  Basemap.Layer.Bathymetry,
                                  basemapConf.bathymetry.url,
                                  Basemap.Text.lift.carried(basemapConf.bathymetry.attribution)
                                )
                              )
                            )
                            val settings = LayeredSettings(layers, catalogue, stored)
                            val underService =
                              environment.get("XPC_SERVICE_NAME").exists(_.contains("histmersion")) ||
                                environment.contains("INVOCATION_ID")
                            val stop =
                              ServerStop(
                                if underService then Page.Restart.Restartable else Page.Restart.Manual,
                                restartCode
                              )
                            val composition = Composition(
                              settings = settings,
                              access = access,
                              roles = roles,
                              info = Info(Info.Name("Histmersion"), Info.Version("next")),
                              build = About.Build(
                                version = Info.Version("next"),
                                gitCommit = None,
                                commitDate = None,
                                dirty = About.Build.Dirty(false),
                                licence = Some(About.Build.Licence("AGPL-3.0-or-later")),
                                sourceUrl = Some(source)
                              ),
                              schema = schema,
                              jobs = JobService(
                                opened.transactor,
                                PostgresJobRepository(),
                                clock,
                                Ids(clock, SecureRandom())
                              ),
                              ui = ui,
                              webBuild = build,
                              sessions = SessionKey.random(SecureRandom()),
                              bookmarks = BookmarkService(
                                transactor = opened.transactor,
                                repository = PostgresBookmarkRepository(),
                                site = BookmarkService.Site(
                                  clock = clock,
                                  ids = Ids(clock, SecureRandom()),
                                  origin = origin.id,
                                  referables = Referables.none
                                )
                              ),
                              periods =
                                PeriodService(opened.transactor, PostgresPeriodRepository(), PeriodService.Site(clock)),
                              periodsSources = PeriodsSources(
                                seedDocument = () =>
                                  Files
                                    .mount(Location.DataDirectory, dataRoot)
                                    .flatMap(_.read(periodsConf.seedFile))
                                    .flatMap(content => document(content.text)),
                                download = _ => Http.open(client)(http ?=> fetch(http)(periodsConf.periodoUrl)),
                                collections = periodsConf.periodoCollections.map(id =>
                                  PeriodsOperations.Collection.lift.carried(id)
                                )
                              ),
                              periodsBounds =
                                PeriodoDataset.Bounds(minYear = periodsConf.minYear, maxYear = periodsConf.maxYear),
                              places = PlaceService(
                                opened.transactor,
                                PostgresPlaceRepository(),
                                PlaceService.Site(modernFrom = placesConf.modernFrom),
                                referrers = Referrers(Vector(PostgresPlaceSourceReferrer()))
                              ),
                              gazetteer = GazetteerService(
                                opened.transactor,
                                PostgresGazetteerRepository(),
                                GazetteerService.Site(
                                  placeholderMin =
                                    Geocode.PlaceholderMin.lift.carried(placesConf.geocodePlaceholderMin),
                                  openStartWindowYears =
                                    Gazetteer.WindowYears.lift.carried(placesConf.sources.openStartWindowYears),
                                  pointAreaKinds = Gazetteer.DefaultPointAreaKinds.toSet,
                                  batch = GazetteerService.BatchSize.lift.carried(placesConf.sources.batch)
                                )
                              ),
                              gazetteerFiles = gazetteerFiles,
                              gazetteerLimits = GazetteerControllers.Limits(
                                importBatch = GazetteerService.BatchSize.lift.carried(placesConf.importBatch),
                                toleranceKm = GazetteerService.ToleranceKm.lift.carried(placesConf.pointToleranceKm)
                              ),
                              gazetteerSettings = CatalogueJobs.Settings(
                                batch = GazetteerService.BatchSize.lift.carried(placesConf.sources.batch),
                                toleranceKm = GazetteerService.ToleranceKm.lift.carried(placesConf.pointToleranceKm),
                                pointAreaKinds = Gazetteer.DefaultPointAreaKinds.toSet
                              ),
                              basemap = BasemapService(
                                basemapStore,
                                HttpBasemapFetch(summon[Http^], basemapGrants),
                                basemapSite
                              ),
                              basemapSite = basemapSite,
                              clock = clock,
                              placesLimits = PlacesControllers.Limits(
                                search = PlacesControllers.Limits.Search.lift.carried(placesConf.searchLimit),
                                children = PlacesControllers.Limits.Children.lift.carried(placesConf.childrenLimit),
                                tree = PlacesControllers.Limits.Tree.lift.carried(placesConf.treeLimit),
                                treeDepth = PlacesControllers.Limits.TreeDepth.lift.carried(placesConf.treeDepth),
                                geoMax = PlacesControllers.Limits.GeoMax.lift.carried(placesConf.geoMaxLimit),
                                maxPage = maxPage
                              ),
                              notes = NoteService(
                                transactor = opened.transactor,
                                repository = PostgresNoteRepository(),
                                site = NoteService.Site(
                                  clock = clock,
                                  ids = Ids(clock, SecureRandom()),
                                  origin = origin.id,
                                  referables = Referables.none
                                )
                              ),
                              listLimit = listLimit,
                              mcpLimits = mcpLimits,
                              reloading = Reloading(graph, settings, reload.drain),
                              restarter = stop
                            )
                            val hosts = layers.resolved.getStringList("histmersion.server.host").asScala.toList
                            val port = layers.resolved.getInt("histmersion.server.port")
                            Logger.root.info(s"Histmersion listening on ${hosts.mkString(", ")}, port ${port.toString}")
                            Scope.every(database.lockCheck.every)(
                              held
                                .check()
                                .left
                                .foreach(problems =>
                                  Logger.root.error(s"the database is no longer held: ${problems.toString}")
                                )
                            )
                            Scope.every(java.time.Duration.ofSeconds(1))(
                              composition.authorizer
                                .lend(Grant.CatalogueWrite, Principal.Local)(composition.runner.drain())
                                .left
                                .foreach(problems =>
                                  Logger.root.error(s"a background job failed: ${problems.toString}")
                                )
                            )
                            Scope.every(java.time.Duration.ofSeconds(1))(
                              composition.authorizer
                                .lend(Grant.SettingsWrite, Principal.Local)(composition.basemapRunner.drain())
                                .left
                                .foreach(problems => Logger.root.error(s"a basemap job failed: ${problems.toString}"))
                            )
                            reload.watching match
                              case Reload.Watching.Off          => ()
                              case Reload.Watching.On(debounce) =>
                                Files.mount(Location.UserConfig, root) match
                                  case Left(problems) =>
                                    Logger.root.error(s"the settings file cannot be watched: ${problems.toString}")
                                  case Right(watched) =>
                                    Watcher(watched, Key("histmersion.conf")).watch(debounce.period) { () =>
                                      val reloaded = composition.reloading.reload()
                                      reloaded.result match
                                        case Reload.Result.Refused(problems) =>
                                          Logger.root.error(
                                            s"the changed settings were not applied: ${problems.toString}"
                                          )
                                        case Reload.Result.Unchanged =>
                                          Logger.root.info(
                                            s"the settings file changed; nothing applies in place, " +
                                              s"restart for ${reloaded.changes.restartOnly.mkString(", ")}"
                                          )
                                        case Reload.Result.Published(rebuilt, _, _) =>
                                          Logger.root.info(
                                            s"the settings were reloaded: generation ${reloaded.generation.toString}, " +
                                              s"rebuilt ${rebuilt.mkString(", ")}"
                                          )
                                    }
                            val options = composition.options
                            val endpoints =
                              composition.served.toList ++ WebPage(
                                index,
                                loader,
                                build,
                                composition.authentication
                              ).endpoints
                            val binding = summon[Scope].lending(
                              NettySyncServer(
                                options,
                                NettyConfig.default.eventLoopConfig(NettyConfig.EventLoopConfig.nio)
                              )
                                .host(hosts.headOption.getOrElse("127.0.0.1"))
                                .port(port)
                                .addEndpoints(endpoints)
                                .start()
                            )
                            val asked = stop.awaited()
                            Logger.root.info(
                              s"restarting: exit ${asked.code.toString}, for the service to start the server again"
                            )
                            binding.stop()
                            asked
                          }
                      }
              }
            }
      }
    } match
      case Left(problems) =>
        Logger.root.error(s"the database could not be opened: ${problems.toString}")
        ServerExit.Failed
      case Right(Left(problems)) =>
        Logger.root.error(s"another server holds the database: ${problems.toString}")
        ServerExit.Failed
      case Right(Right(exit)) => exit
    started.left.map { problem =>
      Logger.root.error(s"the settings could not be read: $problem")
      ServerExit.Failed
    }.merge

  val exit = arguments match
    case Seq("--self-check") =>
      selfCheck()
      ServerExit.Stopped
    case Seq() => serve()
    case _     =>
      Logger.root.error(s"unknown arguments: ${arguments.mkString(" ")}; only --self-check")
      ServerExit.Usage
  if exit != ServerExit.Stopped then System.exit(exit.code)

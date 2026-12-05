package com.histmersion.server

import com.histmersion.api.settings.instance.Info
import com.histmersion.config.database.DatabaseConfig
import com.histmersion.config.settings.{AccessConfig, LayeredSettings, Layers, ReferenceConf, ReloadConfig}
import com.histmersion.domain.personal.{
  BookmarkService,
  NoteService,
  PostgresBookmarkRepository,
  PostgresNoteRepository,
  Referables
}
import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import com.histmersion.util.database.{Database, Instance}
import com.histmersion.util.identity.{Ids, OriginService, PostgresOriginRepository}
import java.security.SecureRandom
import java.time.Clock
import com.histmersion.util.runtime.{Graph, Scope}
import com.histmersion.util.settings.Reload
import com.histmersion.util.storage.{Files, Key, Location, Root, Watcher}
import hearth.kindlings.sconfigderivation.ConfigReader
import org.ekrich.config.ConfigValueFactory
import scala.jdk.CollectionConverters.*
import scribe.Logger
import sttp.tapir.server.netty.NettyConfig
import sttp.tapir.server.netty.sync.NettySyncServer

@main def histmersionServer(arguments: String*): Unit =
  val loader = classOf[Composition].getClassLoader
  val stream = loader.getResourceAsStream("reference.conf")
  val reference =
    try String(stream.readAllBytes(), "UTF-8")
    finally stream.close()

  def selfCheck(): Unit =
    val catalogue = ReferenceConf.of(reference).catalogue
    Logger.root.info(
      s"hello from the capture-checked native server: reference.conf read, ${catalogue.settings.size.toString} settings"
    )

  def serve(): Unit =
    val environment = System.getenv().asScala.toMap
    val configDirectory = environment
      .get("HISTMERSION_CONFIG_DIR")
      .getOrElse(s"${System.getProperty("user.home")}/.config/histmersion")
    val clock = Clock.systemUTC()
    val started = for
      root <- ConfigReader[Root].from(ConfigValueFactory.fromAnyRef(configDirectory)).left.map(_.toString)
      files <- Files.mount(Location.UserConfig, root).left.map(_.toString)
      userText = Option
        .when(files.exists(Key("histmersion.conf")))(files.read(Key("histmersion.conf")))
        .flatMap(_.toOption)
      userFile = Layers.UserFile(path = Some(s"$configDirectory/histmersion.conf"), text = userText.map(_.text))
      layers <- Layers.of(reference, userFile, environment).left.map(_.toString)
      database <- DatabaseConfig.settings(layers.resolved).left.map(_.toString)
      access <- AccessConfig.access(layers.resolved).left.map(_.toString)
      reload <- ReloadConfig.settings(layers.resolved).left.map(_.toString)
      graph = Graph(layers, clock)
      listLimit <- Composition.listLimit(graph).left.map(_.toString)
    yield
      val catalogue = ReferenceConf.of(reference).catalogue
      Database.open(database, Instance.Holder("histmersion-server")) { opened =>
        opened.holding {
          opened
            .migrate()
            .flatMap(schema =>
              OriginService(opened.transactor, PostgresOriginRepository()).here().map(origin => (schema, origin))
            ) match
            case Left(problems) =>
              Logger.root.error(s"the database could not be migrated or names no origin: ${problems.toString}")
            case Right((schema, origin)) =>
              val composition = Composition(
                settings = LayeredSettings(layers, catalogue, StoredSettingsFile(root)),
                access = access,
                info = Info(Info.Name("Histmersion"), Info.Version("next")),
                schema = schema,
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
                reloading = Reloading(graph, StoredSettingsFile(root), reload.drain)
              )
              val hosts = layers.resolved.getStringList("histmersion.server.host").asScala.toList
              val port = layers.resolved.getInt("histmersion.server.port")
              val held = summon[Database.Held]
              Logger.root.info(s"Histmersion listening on ${hosts.mkString(", ")}, port ${port.toString}")
              Scope.supervised {
                Scope.every(database.lockCheck.every)(
                  held
                    .check()
                    .left
                    .foreach(problems => Logger.root.error(s"the database is no longer held: ${problems.toString}"))
                )
                reload.watching match
                  case Reload.Watching.Off          => ()
                  case Reload.Watching.On(debounce) =>
                    Files.mount(Location.UserConfig, root) match
                      case Left(problems) =>
                        Logger.root.error(s"the settings file cannot be watched: ${problems.toString}")
                      case Right(watched) =>
                        Watcher(watched, Key("histmersion.conf")).watch(debounce.period) { () =>
                          composition.reloading.reload() match
                            case Left(problems) =>
                              Logger.root.error(s"the changed settings were not applied: ${problems.toString}")
                            case Right(reloaded) =>
                              Logger.root.info(
                                s"the settings were reloaded: generation ${reloaded.generation.toString}, " +
                                  s"rebuilt ${reloaded.rebuilt.mkString(", ")}"
                              )
                        }
                NettySyncServer(
                  composition.options,
                  NettyConfig.default.eventLoopConfig(NettyConfig.EventLoopConfig.nio)
                )
                  .host(hosts.headOption.getOrElse("127.0.0.1"))
                  .port(port)
                  .addEndpoints(composition.endpoints.toList)
                  .startAndWait()
              }
        }
      } match
        case Left(problems)        => Logger.root.error(s"the database could not be opened: ${problems.toString}")
        case Right(Left(problems)) => Logger.root.error(s"another server holds the database: ${problems.toString}")
        case Right(Right(()))      => ()
    started.left.foreach(problem => Logger.root.error(s"the settings could not be read: $problem"))

  arguments match
    case Seq("--self-check") => selfCheck()
    case Seq()               => serve()
    case _                   => Logger.root.error(s"unknown arguments: ${arguments.mkString(" ")}; only --self-check")

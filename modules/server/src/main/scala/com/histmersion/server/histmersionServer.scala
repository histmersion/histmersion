package com.histmersion.server

import com.histmersion.api.settings.instance.Info
import com.histmersion.config.database.DatabaseConfig
import com.histmersion.config.settings.{AccessConfig, LayeredSettings, Layers, ReferenceConf}
import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import com.histmersion.util.database.{Database, Instance}
import com.histmersion.util.storage.{Files, Key, Location, Root}
import hearth.kindlings.sconfigderivation.ConfigReader
import org.ekrich.config.ConfigValueFactory
import scala.jdk.CollectionConverters.*
import scribe.Logger
import sttp.tapir.server.netty.sync.NettySyncServer

@main def histmersionServer(): Unit =
  val environment = System.getenv().asScala.toMap
  val loader = classOf[Composition].getClassLoader
  val reference = String(loader.getResourceAsStream("reference.conf").readAllBytes(), "UTF-8")
  val configDirectory = environment
    .get("HISTMERSION_CONFIG_DIR")
    .getOrElse(s"${System.getProperty("user.home")}/.config/histmersion")
  val userFile: Option[String] = ConfigReader[Root].from(ConfigValueFactory.fromAnyRef(configDirectory)) match
    case Left(_)     => None
    case Right(root) =>
      Files.mount(Location.UserConfig, root) match
        case Left(_)      => None
        case Right(files) => files.read(Key("histmersion.conf")).toOption.map(_.text)
  val started = for
    layers <- Layers.of(reference, userFile, environment).left.map(_.toString)
    database <- DatabaseConfig.settings(layers.resolved).left.map(_.toString)
    access <- AccessConfig.access(layers.resolved).left.map(_.toString)
  yield
    val catalogue = ReferenceConf.of(reference).catalogue
    Database.open(database, Instance.Holder("histmersion-server")) { opened =>
      opened.holding {
        opened.migrate() match
          case Left(problems) => Logger.root.error(s"the database could not be migrated: ${problems.toString}")
          case Right(schema)  =>
            val composition = Composition(
              settings = LayeredSettings(layers, catalogue),
              access = access,
              info = Info(Info.Name("Histmersion"), Info.Version("next")),
              schema = schema
            )
            val hosts = layers.resolved.getStringList("histmersion.server.host").asScala.toList
            val port = layers.resolved.getInt("histmersion.server.port")
            Logger.root.info(s"Histmersion listening on ${hosts.mkString(", ")}, port ${port.toString}")
            NettySyncServer()
              .host(hosts.headOption.getOrElse("127.0.0.1"))
              .port(port)
              .addEndpoints(composition.endpoints.toList)
              .startAndWait()
      } match
        case Left(problems) => Logger.root.error(s"another server holds the database: ${problems.toString}")
        case Right(())      => ()
    }
  started.left.foreach(problem => Logger.root.error(s"the settings could not be read: $problem"))

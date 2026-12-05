package com.histmersion.cli

import com.histmersion.cli.kernel.{Exit, Shell, Transport}
import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import com.histmersion.util.console.Console
import com.histmersion.util.storage.Root
import hearth.kindlings.sconfigderivation.ConfigReader
import org.ekrich.config.ConfigValueFactory
import scala.jdk.CollectionConverters.*

@main def histmersionCli(arguments: String*): Unit =
  given console: Console = Console.standard
  val environment = System.getenv().asScala.toMap
  val configDirectory = environment
    .get("HISTMERSION_CONFIG_DIR")
    .getOrElse(s"${System.getProperty("user.home")}/.config/histmersion")
  val stream = classOf[UserSettings].getClassLoader.getResourceAsStream("reference.conf")
  val reference =
    try String(stream.readAllBytes(), "UTF-8")
    finally stream.close()
  val reach = ConfigReader[Root].from(ConfigValueFactory.fromAnyRef(configDirectory)) match
    case Left(refused) => Left(UserSettings.Unready.Undecoded(refused.getMessage))
    case Right(root)   => UserSettings(reference, root, environment).reach
  val exit = reach match
    case Left(unready) =>
      console.problem(unready.sentence)
      unready.exit
    case Right(reached) =>
      Transport.live(transport => Shell(transport, reached, CatalogueRendering.every).run(arguments.toVector))
  if exit != Exit.Done then System.exit(exit.code)

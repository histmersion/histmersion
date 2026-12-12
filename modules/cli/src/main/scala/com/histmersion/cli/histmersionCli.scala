package com.histmersion.cli

import com.histmersion.cli.kernel.{Exit, Shell, Transport}
import hearth.kindlings.optics.syntax.*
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
      val options = Shell.Options.of(arguments.toVector)
      PeriodsFiles.arguments(options.rest) match
        case Left(sentence) =>
          console.problem(sentence)
          Exit.Usage
        case Right(rest) =>
          Transport.live(transport =>
            Shell(
              transport,
              reached.reach,
              CatalogueRendering.every,
              JobFollowing.every(reached.following, JobFollowing.Pause.waiting)
            ).run(options.modify(_.rest).setTo(rest))
          )
  if exit != Exit.Done then System.exit(exit.code)

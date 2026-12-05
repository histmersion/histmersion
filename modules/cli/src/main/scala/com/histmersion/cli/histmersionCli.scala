package com.histmersion.cli

import com.histmersion.cli.kernel.{Exit, Shell, Transport}
import com.histmersion.util.console.Console
import scala.jdk.CollectionConverters.*

@main def histmersionCli(arguments: String*): Unit =
  given Console = Console.standard
  val environment = System.getenv().asScala.toMap
  val exit =
    Transport.live(transport => Shell(transport, environment, CatalogueRendering.every).run(arguments.toVector))
  if exit != Exit.Done then System.exit(exit.code)

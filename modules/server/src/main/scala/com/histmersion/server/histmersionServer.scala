package com.histmersion
package server

import kernel.boundary.config.NewtypeConfig.given
import util.runtime.Startup
import util.storage.Root
import util.storage.inspection.Inspector

import hearth.kindlings.sconfigderivation.ConfigReader
import io.netty.buffer.ByteBufAllocator
import org.ekrich.config.ConfigValueFactory
import scribe.Logger

import java.time.Clock

import scala.jdk.CollectionConverters.*

@main def histmersionServer(arguments: String*): Unit = Startup.onMain {
  val _ = System.setProperty("io.netty.allocator.type", "unpooled")
  val bundled = Serving.Bundled.read(classOf[Composition].getClassLoader)
  val context = SystemContext(
    environment = System.getenv().asScala.toMap,
    userHome = System.getProperty("user.home"),
    temporary = System.getProperty("java.io.tmpdir"),
    platform =
      if System.getProperty("os.name").contains("Mac") then SystemContext.Platform.MacOs
      else SystemContext.Platform.Other,
    clock = Clock.systemUTC(),
    volumes = Inspector.Volumes.disk
  )
  val exit = arguments match
    case Seq("--self-check")              => Serving.selfCheck(bundled, ByteBufAllocator.DEFAULT, context.clock)
    case Seq("--correct-spans")           => Serving.correctSpans(context, bundled)
    case Seq("--data-check", url, report) => Serving.dataCheck(context, bundled, url = url, report = report)
    case Seq("--plugins", path)           =>
      ConfigReader[Root].from(ConfigValueFactory.fromAnyRef(path)) match
        case Right(report) => Serving.plugins(context, bundled, report)
        case Left(_)       =>
          Logger.root.error(s"--plugins needs an absolute report path, not $path")
          ServerExit.Usage
    case Seq() => Serving.serve(context, bundled, Serving.Listening.untilStopped)
    case _     =>
      Logger.root.error(
        s"unknown arguments: ${arguments.mkString(" ")}; " +
          "only --self-check, --correct-spans, --data-check <jdbc-url> <report.json> or --plugins <report>"
      )
      ServerExit.Usage
  if exit != ServerExit.Stopped then System.exit(exit.code)
}

package com.histmersion
package server

import util.runtime.Startup
import util.storage.inspection.Inspector

import io.netty.buffer.ByteBufAllocator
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
    case Seq("--self-check")              => Serving.selfCheck(bundled, ByteBufAllocator.DEFAULT)
    case Seq("--correct-spans")           => Serving.correctSpans(context, bundled)
    case Seq("--data-check", url, report) => Serving.dataCheck(context, bundled, url = url, report = report)
    case Seq()                            => Serving.serve(context, bundled, Serving.Listening.untilStopped)
    case _                                =>
      Logger.root.error(
        s"unknown arguments: ${arguments.mkString(" ")}; " +
          "only --self-check, --correct-spans or --data-check <jdbc-url> <report.json>"
      )
      ServerExit.Usage
  if exit != ServerExit.Stopped then System.exit(exit.code)
}

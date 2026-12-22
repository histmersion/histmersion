package com.histmersion
package server

import util.storage.inspection.Inspector

import scribe.Logger

import java.time.Clock

import scala.jdk.CollectionConverters.*

@main def histmersionServer(arguments: String*): Unit =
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
    case Seq("--self-check")    => Serving.selfCheck(bundled, context.clock)
    case Seq("--correct-spans") => Serving.correctSpans(context, bundled)
    case Seq()                  => Serving.serve(context, bundled, Serving.Listening.untilStopped)
    case _                      =>
      Logger.root.error(s"unknown arguments: ${arguments.mkString(" ")}; only --self-check or --correct-spans")
      ServerExit.Usage
  if exit != ServerExit.Stopped then System.exit(exit.code)

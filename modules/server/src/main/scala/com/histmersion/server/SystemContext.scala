package com.histmersion
package server

import com.histmersion.config.{Environment, UserPaths}

import java.time.Clock
import com.histmersion.util.time.Timer
import com.histmersion.util.time.SystemTimer
import com.histmersion.util.time.Pause
import com.histmersion.util.time.ThreadPause
import com.histmersion.util.system.JvmHome
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.Server)
final case class SystemContext(
    clock: Clock,
    environment: Environment,
    userPaths: UserPaths,
    timer: Timer = new SystemTimer,
    pause: Pause = new ThreadPause,
    memory: Option[ByteCount] = None
)

object SystemContext:
  def jvmHome(): JvmHome = JvmHome(java.nio.file.Path.of(System.getProperty("user.home")))
  val isolated: SystemContext =
    SystemContext(Clock.systemUTC(), Environment.empty, UserPaths(Environment.empty, UserPaths.OsName("")))

package com.histmersion.server

import com.histmersion.util.identity.Ids
import java.security.SecureRandom
import java.time.Clock
import scribe.Logger

@main def histmersionServer(): Unit =
  final class Instance
  val id = Ids(Clock.systemUTC(), SecureRandom()).next[Instance]()
  Logger.root.info(
    s"hello from the capture-checked native server: instance id version 7 ${id.isVersion7.toString}, created ${id.createdAt.toString}"
  )

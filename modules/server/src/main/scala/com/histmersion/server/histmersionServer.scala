package com.histmersion.server

import com.histmersion.domain.kernel.entity.Id
import java.security.SecureRandom
import java.time.Clock
import scribe.Logger

@main def histmersionServer(): Unit =
  final class Instance
  val random = SecureRandom()
  val id = Id.v7[Instance](Clock.systemUTC().instant(), Id.Random(high = random.nextLong(), low = random.nextLong()))
  Logger.root.info(
    s"hello from the capture-checked native server: instance id version 7 ${id.isVersion7.toString}, created ${id.createdAt.toString}"
  )

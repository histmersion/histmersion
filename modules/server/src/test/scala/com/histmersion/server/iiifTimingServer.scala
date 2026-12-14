package com.histmersion
package server

import util.runtime.Scope
import util.settings.Access

import sttp.shared.Identity
import sttp.tapir.{endpoint, stringToPath}
import sttp.tapir.server.netty.NettyConfig
import sttp.tapir.server.netty.sync.NettySyncServer

import java.util.concurrent.{CountDownLatch, TimeUnit}

@main def iiifTimingServer(): Unit =
  val loopback = Access.Written("127.0.0.0/8").network.getOrElse(throw IllegalStateException("no network"))
  val composition = TestComposition(LibraryOracleServer.bundled, Vector(loopback), TestComposition.owner).composition
  val finished = CountDownLatch(1)
  val done = endpoint.post.in("_m7_iiif_done").serverLogicSuccess[Identity](_ => finished.countDown())
  Scope.supervisedWith(composition) {
    val binding = summon[Scope].lendingWith(composition)(
      NettySyncServer(composition.options, NettyConfig.default.eventLoopConfig(NettyConfig.EventLoopConfig.nio))
        .host("127.0.0.1")
        .port(0)
        .addEndpoints((composition.served :+ done).toList)
        .start()
    )
    println(s"M7_IIIF_PORT ${binding.port}")
    if !finished.await(10, TimeUnit.MINUTES) then throw IllegalStateException("IIIF timing exceeded ten minutes")
  }

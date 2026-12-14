package com.histmersion
package server

import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.media.assets.{Asset, Bytes, Mime, Name, NewFigure}
import util.runtime.Scope
import util.settings.Access

import scribe.Logger
import sttp.shared.Identity
import sttp.tapir.{byteArrayBody, endpoint, path, stringToPath}
import sttp.tapir.server.netty.NettyConfig
import sttp.tapir.server.netty.sync.NettySyncServer

import java.util.concurrent.{CountDownLatch, TimeUnit}

@main def iiifTimingServer(): Unit =
  val loopback = Access.Written("127.0.0.0/8").network.getOrElse(throw IllegalStateException("no network"))
  val composition = TestComposition(LibraryOracleServer.bundled, Vector(loopback), TestComposition.owner).composition
  val finished = CountDownLatch(1)
  val done = endpoint.post.in("_m7_iiif_done").serverLogicSuccess[Identity](_ => finished.countDown())
  val seed = endpoint.post.in("_m7_iiif_seed").in(path[Int]("width")).in(byteArrayBody).serverLogicSuccess[Identity] {
    (width, bytes) =>
      val name = width match
        case 1280 => Name("image-1280.png")
        case 2048 => Name("image-2048.png")
        case 4096 => Name("image-4096.png")
        case _    => throw IllegalArgumentException("unexpected fixture size")
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      val figure = NewFigure(name, Mime("image/png"), Bytes.from(bytes.toVector), None, None)
      val _ = composition.assets
        .addFigures(
          Asset.Source("zqiiif2026_timing"),
          Vector(figure),
          Creator.Unattributed(Creator.Surface.Rest)
        )
        .fold(problems => throw IllegalStateException(problems.toString), identity)
      ()
  }
  Scope.supervisedWith(composition) {
    val binding = summon[Scope].lendingWith(composition)(
      NettySyncServer(composition.options, NettyConfig.default.eventLoopConfig(NettyConfig.EventLoopConfig.nio))
        .host("127.0.0.1")
        .port(0)
        .addEndpoints((composition.served ++ Vector(done, seed)).toList)
        .start()
    )
    Logger.root.info(s"M7_IIIF_PORT ${binding.port}")
    if !finished.await(10, TimeUnit.MINUTES) then throw IllegalStateException("IIIF timing exceeded ten minutes")
  }

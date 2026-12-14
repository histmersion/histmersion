package com.histmersion
package server

import domain.media.assets.{Bytes, Iiif, ImageRenderer}
import kernel.boundary.text.Show.shown
import util.runtime.Scope
import util.settings.Access

import munit.FunSuite
import sttp.client4.{asByteArrayAlways, basicRequest, DefaultSyncBackend}
import sttp.model.{Method, Uri}
import sttp.tapir.server.netty.NettyConfig
import sttp.tapir.server.netty.sync.NettySyncServer

import java.nio.charset.StandardCharsets.UTF_8

final class IiifHttpSuite extends FunSuite:
  private val budget = Iiif.Budget(
    Iiif.ByteBudget(1048576),
    Iiif.PixelBudget(1000000L),
    Iiif.PixelBudget(1000000L),
    Iiif.ByteBudget(1048576)
  )

  test("valid IIIF sizes, crops and formats retain dimensions and HTTP headers"):
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    val composition = TestComposition(LibraryOracleServer.bundled, Vector(loopback), TestComposition.owner).composition
    Scope.supervisedWith(composition) {
      val binding = summon[Scope].lendingWith(composition)(
        NettySyncServer(composition.options, NettyConfig.default.eventLoopConfig(NettyConfig.EventLoopConfig.nio))
          .host("127.0.0.1")
          .port(0)
          .addEndpoints(composition.served.toList)
          .start()
      )
      val client = DefaultSyncBackend()
      try
        Vector(1, 4).foreach { index =>
          val capture = MediaOracle.captures(index)
          val response = basicRequest
            .method(
              Method.unsafeApply(capture.request.method),
              Uri.unsafeParse(s"http://127.0.0.1:${binding.port}${capture.request.path}")
            )
            .contentType("application/json")
            .body(String(MediaOracle.checked(capture.request.body).toArray, UTF_8))
            .send(client)
          assertEquals(response.code.code, capture.response.status, response.body.toString)
        }
        val base = s"http://127.0.0.1:${binding.port}/iiif/zqfig2001_tell/fig-a.png"
        val info = basicRequest.get(Uri.unsafeParse(s"$base/info.json")).send(client)
        assertEquals(info.code.code, 200)
        assertEquals(info.header("Access-Control-Allow-Origin"), Some("*"))
        Vector(
          ("full/max/0/default.png", 64, 48),
          ("full/32,/0/default.jpg", 32, 24),
          ("full/,12/0/default.jpeg", 16, 12),
          ("full/30,20/0/default.png", 30, 20),
          ("full/!30,20/0/default.png", 27, 20),
          ("10,10,20,20/max/0/default.png", 20, 20),
          ("60,40,20,20/max/0/default.png", 4, 8)
        ).foreach { (path, width, height) =>
          val response = basicRequest.get(Uri.unsafeParse(s"$base/$path")).response(asByteArrayAlways).send(client)
          assertEquals(response.code.code, 200, path)
          assertEquals(response.header("Access-Control-Allow-Origin"), Some("*"))
          assertEquals(response.header("Cache-Control"), Some("public, max-age=31536000, immutable"))
          assertEquals(
            response.header("Content-Type"),
            Some(if path.endsWith("png") then "image/png" else "image/jpeg")
          )
          assertEquals(
            ImageRenderer
              .info(Bytes.from(response.body.toVector), budget)
              .map(size => (size.width.shown, size.height.shown)),
            Right((width.toString, height.toString))
          )
        }
        val refused = basicRequest.get(Uri.unsafeParse(s"$base/pct:10,10,50,50/30,20/0/default.png")).send(client)
        assertEquals(refused.code.code, 400)
        assert(refused.body.merge.contains("'pct:10,10,50,50' is not an IIIF region (e.g. full, 10,20,300,400)"))
      finally client.close()
    }

package com.histmersion
package server

import api.media.pictures.Picture
import kernel.boundary.text.Show.shown
import util.runtime.Scope
import util.settings.Access

import com.github.plokhotnyuk.jsoniter_scala.core.readFromString
import munit.FunSuite
import sttp.client4.DefaultSyncBackend
import sttp.tapir.server.netty.NettyConfig
import sttp.tapir.server.netty.sync.NettySyncServer

final class PictureBookmarkSuite extends FunSuite:
  private def bookmarked[A](use: (MediaReadRoutesSuite.Server, Picture) -> A): A =
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    val composition = TestComposition(TestComposition.bundled, Vector(loopback), TestComposition.owner).composition
    Scope.supervisedWith(composition) {
      val binding = summon[Scope].lendingWith(composition)(
        NettySyncServer(composition.options, NettyConfig.default.eventLoopConfig(NettyConfig.EventLoopConfig.nio))
          .host("127.0.0.1")
          .port(0)
          .addEndpoints((composition.served ++ composition.pages.endpoints).toList)
          .start()
      )
      val client = DefaultSyncBackend()
      try
        val server = MediaReadRoutesSuite.Server(client, binding.port)
        MediaReadRoutesSuite.seeded(server)
        val cove = readFromString[Picture.Page](server.get("/api/media?limit=100").text).items
          .find(_.name.shown == "fig-c.jpg")
          .getOrElse(fail("no cove"))
        val _ = server.written(
          method = "POST",
          path = "/api/bookmarks",
          body = s"""{"target":{"kind":"picture","id":"${cove.uid.shown}"}}"""
        )
        use(server, cove)
      finally client.close()
    }

  test("a picture bookmark reads back with the picture's caption as its title"):
    bookmarked { (server, cove) =>
      val bookmarks = server.get("/api/bookmarks")
      assertEquals(bookmarks.status, 200)
      assert(bookmarks.text.contains(s""""kind":"picture","id":"${cove.uid.shown}""""), bookmarks.text)
      assert(bookmarks.text.contains(""""title":"The cove""""), bookmarks.text)
    }

  test("a picture bookmark is still listed after its source is deleted"):
    bookmarked { (server, cove) =>
      val _ = server.written(method = "POST", path = "/api/sources/zqfig2001_tell/delete", body = """{"apply":true}""")
      val bookmarks = server.get("/api/bookmarks?kind=picture")
      assertEquals(bookmarks.status, 200)
      assert(bookmarks.text.contains(s""""kind":"picture","id":"${cove.uid.shown}""""), bookmarks.text)
    }

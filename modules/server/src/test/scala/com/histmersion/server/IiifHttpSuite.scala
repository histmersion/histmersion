package com.histmersion
package server

import domain.media.assets.{Bytes, Iiif, ImageRenderer}
import kernel.boundary.text.Show.shown

import munit.FunSuite

final class IiifHttpSuite extends FunSuite:
  private val budget = Iiif.Budget(
    Iiif.ByteBudget(1048576),
    Iiif.PixelBudget(1000000L),
    Iiif.PixelBudget(1000000L),
    Iiif.ByteBudget(1048576)
  )

  test("valid IIIF sizes, crops and formats retain dimensions and HTTP headers"):
    MediaReadRoutesSuite.scenario { server =>
      val base = "/iiif/zqfig2001_tell/fig-a.png"
      val info = server.get(s"$base/info.json")
      assertEquals(info.status, 200)
      assertEquals(info.header("Access-Control-Allow-Origin"), None)
      assertEquals(info.header("X-Content-Type-Options"), Some("nosniff"))
      Vector(
        ("full/max/0/default.png", 64, 48),
        ("full/32,/0/default.jpg", 32, 24),
        ("full/,12/0/default.jpeg", 16, 12),
        ("full/30,20/0/default.png", 30, 20),
        ("full/!30,20/0/default.png", 27, 20),
        ("10,10,20,20/max/0/default.png", 20, 20),
        ("60,40,20,20/max/0/default.png", 4, 8)
      ).foreach { (path, width, height) =>
        val response = server.get(s"$base/$path")
        assertEquals(response.status, 200, path)
        assertEquals(response.header("Access-Control-Allow-Origin"), None)
        assertEquals(response.header("Content-Security-Policy"), Some(UtilComposition.contentPolicy))
        assertEquals(response.header("Cache-Control"), Some("public, max-age=31536000, immutable"))
        assertEquals(
          response.header("Content-Type"),
          Some(if path.endsWith("png") then "image/png" else "image/jpeg")
        )
        assertEquals(
          ImageRenderer
            .info(Bytes.from(response.bytes), budget)
            .map(size => (size.width.shown, size.height.shown)),
          Right((width.toString, height.toString))
        )
      }
      val refused = server.get(s"$base/pct:10,10,50,50/30,20/0/default.png")
      assertEquals(refused.status, 400)
      assert(refused.text.contains("'pct:10,10,50,50' is not an IIIF region (e.g. full, 10,20,300,400)"))
    }

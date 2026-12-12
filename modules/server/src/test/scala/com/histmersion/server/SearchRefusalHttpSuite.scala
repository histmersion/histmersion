package com.histmersion
package server

import util.runtime.Scope
import util.settings.Access

import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend}
import sttp.model.Uri
import sttp.tapir.server.netty.sync.NettySyncServer

final class SearchRefusalHttpSuite extends FunSuite:
  private def answered(paths: Vector[String]): Vector[(Int, String)] =
    val loopback = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))
    val composition = TestComposition(LibraryOracleServer.bundled, Vector(loopback), TestComposition.owner).composition
    val server = NettySyncServer(composition.options)
      .host("127.0.0.1")
      .port(0)
      .addEndpoints(composition.served.toList)
    Scope.supervisedWith(composition) {
      val binding = summon[Scope].lendingWith(composition)(server.start())
      val client = DefaultSyncBackend()
      try
        paths.map { path =>
          val response = basicRequest.get(Uri.unsafeParse(s"http://127.0.0.1:${binding.port}$path")).send(client)
          (response.code.code, response.body.merge)
        }
      finally client.close()
    }

  test("an unknown status, sort, facet field or histogram axis is refused in words that name the vocabulary"):
    val sentence =
      "the request names a value the library cannot hold: a citekey, a year, a coordinate, or a word outside " +
        "its vocabulary (a status, sort, facet field, histogram axis or unit)"
    answered(
      Vector(
        "/api/sources?status=nonsense",
        "/api/sources?sort=nonsense",
        "/api/facets?field=nonsense",
        "/api/aggregate?by=nonsense"
      )
    ).foreach { (status, body) =>
      assertEquals(status, 400, body)
      assert(body.contains(sentence), body)
      assert(body.contains("\"case\":\"Malformed\""), body)
    }

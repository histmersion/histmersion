package com.histmersion.server

import com.histmersion.api.kernel.operation.Operation
import com.histmersion.util.runtime.Scope
import com.histmersion.util.settings.Access
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend, UriContext}
import sttp.tapir.server.netty.sync.NettySyncServer
import sttp.tapir.{query, stringToPath}

final class ListenerSuite extends FunSuite:
  private val reference =
    """histmersion {
      |  server {
      |    # The port.
      |    port = 8000
      |    port = ${?HISTMERSION_PORT}
      |  }
      |}
      |""".stripMargin

  private def loopback: Access.Network = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))

  private def answers(paths: Vector[String], trusted: Vector[Access.Network]): Vector[(Int, String)] =
    val endpoints = TestComposition(reference, trusted).composition.endpoints.toList
    Scope.supervised {
      val binding = summon[Scope].lending(NettySyncServer().host("127.0.0.1").port(0).addEndpoints(endpoints).start())
      val backend = DefaultSyncBackend()
      try
        paths.map { path =>
          val answer = basicRequest
            .get(uri"http://127.0.0.1:${binding.port}/api/$path")
            .send(backend)
          (answer.code.code, answer.body.fold(identity, identity))
        }
      finally backend.close()
    }

  test("the instance and settings operations answer over HTTP to the loopback"):
    val found = answers(Vector("version", "health", "session", "settings"), trusted = Vector(loopback))
    assertEquals(found.map(_._1), Vector(200, 200, 200, 200))
    assertEquals(found(0)._2, """{"name":"Histmersion","version":"test"}""")
    assert(found(1)._2.contains(""""schemaVersion":"116""""), found(1)._2)
    assert(found(2)._2.startsWith("""{"principal":"local","permissions":["instance.read","""), found(2)._2)
    assert(found(3)._2.contains(""""key":"histmersion.server.port""""), found(3)._2)

  test("a settings write over HTTP changes the file and the page reads it back"):
    val composition = TestComposition(reference, Vector(loopback)).composition
    val found = Scope.supervised {
      val server = NettySyncServer(composition.options).host("127.0.0.1").port(0)
      val binding = summon[Scope].lending(server.addEndpoints(composition.endpoints.toList).start())
      val backend = DefaultSyncBackend()
      try
        val written = basicRequest
          .post(uri"http://127.0.0.1:${binding.port}/api/settings")
          .body(
            """{"changes":[{"key":"histmersion.server.port","value":"8001"}],"literalConsent":false,"reload":false}"""
          )
          .send(backend)
        val page = basicRequest.get(uri"http://127.0.0.1:${binding.port}/api/settings").send(backend)
        (written.code.code, written.body.fold(identity, identity), page.body.fold(identity, identity))
      finally backend.close()
    }
    assertEquals(found._1, 200, found._2)
    assert(found._2.contains(""""changed":["histmersion.server.port"]"""), found._2)
    assert(found._2.contains(""""created":true"""), found._2)
    assert(found._3.contains(""""value":"8001""""), found._3)

  test("a bookmark is added, listed and removed over HTTP; removed twice, it is not found"):
    val composition = TestComposition(reference, Vector(loopback)).composition
    val found = Scope.supervised {
      val server = NettySyncServer(composition.options).host("127.0.0.1").port(0)
      val binding = summon[Scope].lending(server.addEndpoints(composition.endpoints.toList).start())
      val backend = DefaultSyncBackend()
      try
        val added = basicRequest
          .post(uri"http://127.0.0.1:${binding.port}/api/bookmarks")
          .body("""{"target":{"kind":"source","id":"beckman2003"},"label":"Hittite"}""")
          .send(backend)
        val body = added.body.fold(identity, identity)
        val id = body.drop(body.indexOf("\"id\":\"") + 6).takeWhile(_ != '"')
        val listed = basicRequest.get(uri"http://127.0.0.1:${binding.port}/api/bookmarks?kind=source").send(backend)
        val removed = basicRequest.delete(uri"http://127.0.0.1:${binding.port}/api/bookmarks/$id").send(backend)
        val again = basicRequest.delete(uri"http://127.0.0.1:${binding.port}/api/bookmarks/$id").send(backend)
        Vector(added, listed, removed, again).map(answer => (answer.code.code, answer.body.fold(identity, identity)))
      finally backend.close()
    }
    assertEquals(found.map(_._1), Vector(200, 200, 200, 404), found.toString)
    assert(found(0)._2.contains(""""target":{"kind":"source","id":"beckman2003""""), found(0)._2)
    assert(found(0)._2.contains(""""title":"beckman2003","label":"Hittite""""), found(0)._2)
    assertEquals(found(1)._2, s"[${found(0)._2}]")
    assertEquals(found(2)._2, found(0)._2)
    assert(found(3)._2.startsWith("""{"outcome":"NotFound","problems":[{"group":"bookmark","case":"Missing""""))

  test("a note is added and shown over HTTP; an edit on an older read is a conflict"):
    val composition = TestComposition(reference, Vector(loopback)).composition
    val found = Scope.supervised {
      val server = NettySyncServer(composition.options).host("127.0.0.1").port(0)
      val binding = summon[Scope].lending(server.addEndpoints(composition.endpoints.toList).start())
      val backend = DefaultSyncBackend()
      try
        val added = basicRequest
          .post(uri"http://127.0.0.1:${binding.port}/api/notes")
          .body("""{"target":{"kind":"place","id":"troy"},"text":"compare with Korfmann"}""")
          .send(backend)
        val body = added.body.fold(identity, identity)
        val id = body.drop(body.indexOf("\"id\":\"") + 6).takeWhile(_ != '"')
        val shown = basicRequest.get(uri"http://127.0.0.1:${binding.port}/api/notes/$id").send(backend)
        val stale = basicRequest
          .patch(uri"http://127.0.0.1:${binding.port}/api/notes/$id")
          .body("""{"text":"later","ifUpdatedAt":"2000-01-01T00:00:00Z"}""")
          .send(backend)
        Vector(added, shown, stale).map(answer => (answer.code.code, answer.body.fold(identity, identity)))
      finally backend.close()
    }
    assertEquals(found.map(_._1), Vector(200, 200, 409), found.toString)
    assertEquals(found(1)._2, found(0)._2)
    assert(found(0)._2.contains(""""text":"compare with Korfmann","title":"troy""""), found(0)._2)
    assert(found(2)._2.startsWith("""{"outcome":"Conflict","problems":[{"group":"note","case":"Changed""""))

  test("a request whose input does not decode is answered as the caller's mistake, as an Error"):
    val composition = TestComposition(reference, Vector(loopback)).composition
    val probe = Operation.answering.get.in("api" / "probe").in(query[Int]("limit")).handleSuccess(_ => ())
    val found = Scope.supervised {
      val server = NettySyncServer(composition.options).host("127.0.0.1").port(0).addEndpoint(probe)
      val binding = summon[Scope].lending(server.start())
      val backend = DefaultSyncBackend()
      try
        val answer = basicRequest.get(uri"http://127.0.0.1:${binding.port}/api/probe?limit=many").send(backend)
        (answer.code.code, answer.body.fold(identity, identity))
      finally backend.close()
    }
    assertEquals(
      found,
      (
        400,
        """{"outcome":"Usage","problems":[{"group":"request","case":"Unreadable",""" +
          """"text":"a part of the request cannot be read"}]}"""
      )
    )

  test("a request from a network the settings do not let in is refused with the outcome and its problem"):
    val found = answers(Vector("version"), trusted = Vector.empty)
    assertEquals(found.map(_._1), Vector(403))
    assert(
      found(0)._2.startsWith("""{"outcome":"Refused","problems":[{"group":"access","case":"RefusedNetwork""""),
      found(0)._2
    )

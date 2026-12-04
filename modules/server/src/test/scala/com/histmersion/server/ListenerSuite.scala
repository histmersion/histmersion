package com.histmersion.server

import com.histmersion.api.settings.instance.Info
import com.histmersion.config.settings.{LayeredSettings, Layers, ReferenceConf}
import com.histmersion.util.database.Schema
import com.histmersion.util.runtime.Scope
import com.histmersion.util.settings.Access
import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend, UriContext}
import sttp.tapir.server.netty.sync.NettySyncServer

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

  private def composition(trusted: Vector[Access.Network]): Composition =
    val layers = Layers.of(reference, None, Map.empty).fold(problem => fail(problem.toString), identity)
    Composition(
      settings = LayeredSettings(layers, ReferenceConf.of(reference).catalogue),
      access = Access(
        trusted = trusted,
        authenticated = Vector.empty,
        refused = Vector.empty,
        hosts = Vector.empty,
        origins = Vector.empty,
        key = None
      ),
      info = Info(Info.Name("Histmersion"), Info.Version("test")),
      schema = Schema.Version("116")
    )

  private def answers(paths: Vector[String], trusted: Vector[Access.Network]): Vector[(Int, String)] =
    val endpoints = composition(trusted).endpoints.toList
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

  test("a request from a network the settings do not let in is refused with the outcome and its problem"):
    val found = answers(Vector("version"), trusted = Vector.empty)
    assertEquals(found.map(_._1), Vector(403))
    assert(
      found(0)._2.startsWith("""{"outcome":"Refused","problems":[{"group":"access","case":"RefusedNetwork""""),
      found(0)._2
    )

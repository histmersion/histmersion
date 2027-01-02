package com.histmersion
package server

import util.identity.Ids
import util.log.{LogInbox, Tracing}
import util.log.LogService.Event

import io.netty.buffer.Unpooled
import io.netty.channel.embedded.EmbeddedChannel
import io.netty.handler.codec.http.{
  DefaultFullHttpRequest,
  DefaultFullHttpResponse,
  DefaultHttpContent,
  DefaultHttpResponse,
  DefaultLastHttpContent,
  HttpMethod,
  HttpResponseStatus,
  HttpVersion
}
import munit.FunSuite
import sttp.tapir.{endpoint, path, stringToPath}

import java.nio.charset.StandardCharsets.UTF_8
import java.util.Random

final class DeparturesSuite extends FunSuite:
  private val routes: Vector[ServerLog.Departures.Route] = Vector(
    ServerLog.Departures.Route.of(endpoint.get.in("api" / "sources" / path[String]("citekey"))),
    ServerLog.Departures.Route.of(endpoint.get.in("api" / "histogram")),
    ServerLog.Departures.Route.of(endpoint.post.in("api" / "histogram"))
  )

  final private class Watched:
    private val ids = Ids(TestDefaults.clock, Random(41))
    val inbox: LogInbox = LogInbox(TestDefaults.recording, TestDefaults.clock, ids)
    val channel: EmbeddedChannel = EmbeddedChannel(
      ServerLog.Departures(
        routes = routes,
        inbox = inbox,
        tracing = Tracing(ids),
        recording = TestDefaults.recording,
        clock = TestDefaults.clock
      )
    )

    def asked(method: HttpMethod, uri: String): Unit =
      val _ = channel.writeInbound(DefaultFullHttpRequest(HttpVersion.HTTP_1_1, method, uri))
      val _ = channel.readInbound[Object]()

    def abandoned: Vector[Event.What] =
      val _ = channel.finishAndReleaseAll()
      inbox.taken().map(_.what).collect { case what @ Event.What.RequestAbandoned(_, _, _) => what }

  private def body: DefaultHttpContent = DefaultHttpContent(Unpooled.copiedBuffer("partial", UTF_8))

  test("a client that leaves before any answer is logged with the operation's template and its method"):
    val watched = Watched()
    watched.asked(HttpMethod.GET, "/api/sources/zqalpha1990_tell?brief=true")
    assertEquals(
      watched.abandoned,
      Vector(
        Event.What.RequestAbandoned(
          operation = Event.Operation("/api/sources/{citekey}"),
          method = Event.Method("GET"),
          ms = Event.Millis(0L)
        )
      )
    )

  test("a client that leaves in the middle of a streamed answer is logged"):
    val watched = Watched()
    watched.asked(HttpMethod.GET, "/api/histogram")
    val _ = watched.channel.writeOutbound(DefaultHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.OK), body)
    assertEquals(watched.abandoned.map(_.kind), Vector(Event.Kind.RequestAbandoned))

  test("an answer written whole, streamed or in one piece, is no departure"):
    val streamed = Watched()
    streamed.asked(HttpMethod.GET, "/api/histogram")
    val _ = streamed.channel.writeOutbound(
      DefaultHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.OK),
      body,
      DefaultLastHttpContent()
    )
    assertEquals(streamed.abandoned, Vector.empty)
    val whole = Watched()
    whole.asked(HttpMethod.POST, "/api/histogram")
    val _ = whole.channel.writeOutbound(DefaultFullHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.OK))
    assertEquals(whole.abandoned, Vector.empty)

  test("a 100 Continue is not the answer: leaving after it is a departure"):
    val watched = Watched()
    watched.asked(HttpMethod.POST, "/api/histogram")
    val _ = watched.channel.writeOutbound(DefaultFullHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.CONTINUE))
    assertEquals(watched.abandoned.map(_.kind), Vector(Event.Kind.RequestAbandoned))

  test("the next request on a kept-alive connection is watched afresh, and an idle close is no departure"):
    val watched = Watched()
    watched.asked(HttpMethod.GET, "/api/histogram")
    val _ = watched.channel.writeOutbound(DefaultFullHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.OK))
    watched.asked(HttpMethod.POST, "/api/histogram")
    assertEquals(
      watched.abandoned.collect { case Event.What.RequestAbandoned(operation, method, _) => (operation, method) },
      Vector((Event.Operation("/api/histogram"), Event.Method("POST")))
    )
    val idle = Watched()
    assertEquals(idle.abandoned, Vector.empty)

  test("a counted path leaves no event of its own, and an unknown path is named as no route"):
    val counted = Watched()
    counted.asked(HttpMethod.GET, "/api/health")
    assertEquals(counted.abandoned, Vector.empty)
    val unknown = Watched()
    unknown.asked(HttpMethod.DELETE, "/api/histogram")
    assertEquals(
      unknown.abandoned.collect { case Event.What.RequestAbandoned(operation, _, _) => operation },
      Vector(Event.Operation("(no route)"))
    )

  test("the operation is the first route, in the server's order, whose method and path match"):
    assertEquals(
      ServerLog.Departures.Route.operation(routes = routes, method = "post", path = "/api/histogram/"),
      Event.Operation("/api/histogram")
    )
    assertEquals(
      ServerLog.Departures.Route.operation(routes = routes, method = "GET", path = "/api/sources"),
      Event.Operation("(no route)")
    )

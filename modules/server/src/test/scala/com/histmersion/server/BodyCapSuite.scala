package com.histmersion
package server

import io.netty.buffer.Unpooled
import io.netty.channel.embedded.EmbeddedChannel
import io.netty.handler.codec.http.{
  DefaultFullHttpResponse,
  DefaultHttpContent,
  DefaultHttpRequest,
  DefaultLastHttpContent,
  FullHttpResponse,
  HttpContent,
  HttpHeaderNames,
  HttpMethod,
  HttpRequest,
  HttpResponseStatus,
  HttpUtil,
  HttpVersion
}
import munit.FunSuite
import sttp.tapir.{endpoint, path, query, stringToPath}

import java.nio.charset.StandardCharsets.UTF_8

final class BodyCapSuite extends FunSuite:
  private val refusal = BodyCap.Refusal(413, """{"outcome":"usage"}""".getBytes(UTF_8))
  private val limit: Composition.BodyLimit = Composition.BodyLimit(16L)

  private val upload = BodyCap.Route.of(
    endpoint.post.in("api" / "ingest").in(query[Option[String]]("citekey")),
    limit,
    refusal
  )

  private val original =
    BodyCap.Route.of(endpoint.get.in("api" / "sources" / path[String]("citekey") / "original"), limit, refusal)

  private def channel: EmbeddedChannel = EmbeddedChannel(BodyCap(Vector(upload)))

  private def request(uri: String, chunked: Boolean): HttpRequest =
    val head = DefaultHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.POST, uri)
    if chunked then HttpUtil.setTransferEncodingChunked(head, true) else HttpUtil.setContentLength(head, 64L)
    head

  private def chunk(bytes: Int): HttpContent = DefaultHttpContent(Unpooled.wrappedBuffer(Array.fill(bytes)(1.toByte)))

  private def refused(channel: EmbeddedChannel): FullHttpResponse =
    Option(channel.readOutbound[Object]())
      .collect { case response: FullHttpResponse => response }
      .getOrElse(fail("no refusal was written"))

  test("a route matches its method and path, captures and all, and leaves the query out"):
    assertEquals(upload.path, Vector(BodyCap.Segment.Fixed("api"), BodyCap.Segment.Fixed("ingest")))
    assert(upload.caps("POST", BodyCap.Route.segments("/api/ingest")))
    assert(upload.caps("post", BodyCap.Route.segments("/api/ingest/")))
    assert(!upload.caps("GET", BodyCap.Route.segments("/api/ingest")))
    assert(!upload.caps("POST", BodyCap.Route.segments("/api/ingest/local")))
    assert(!upload.caps("POST", BodyCap.Route.segments("/api")))
    assert(original.caps("GET", BodyCap.Route.segments("/api/sources/zz_a/original")))
    assert(!original.caps("GET", BodyCap.Route.segments("/api/sources/original")))

  test("the route after the named ones caps every other request, /mcp and the root included"):
    val everything = BodyCap.Route.everything(limit, refusal)
    assert(everything.caps("POST", BodyCap.Route.segments("/mcp")))
    assert(everything.caps("PUT", BodyCap.Route.segments("/api/settings")))
    assert(everything.caps("GET", BodyCap.Route.segments("/")))
    val capped = EmbeddedChannel(BodyCap(Vector(upload, everything)))
    assert(!capped.writeInbound(request("/mcp", chunked = false)))
    assertEquals(refused(capped).status, HttpResponseStatus.REQUEST_ENTITY_TOO_LARGE)
    assert(!Composition.BodyLimit.exceeded(Composition.BodyLimit.streamed, Long.MaxValue))

  test("segments match one by one, a capture takes one, a rest takes all that is left"):
    import BodyCap.Segment.{matches, Fixed, One, Rest}
    assert(matches(Nil, Nil))
    assert(!matches(Nil, List("a")))
    assert(matches(List(Fixed("a"), Rest), List("a", "b", "c")))
    assert(matches(List(Fixed("a"), Rest), List("a")))
    assert(matches(List(One, Fixed("b")), List("x", "b")))
    assert(!matches(List(One), Nil))
    assert(!matches(List(Fixed("a")), List("b")))
    assert(!matches(List(Fixed("a")), Nil))

  test("a chunked body that passes the limit is refused with the 413 and the connection closed"):
    val capped = channel
    assert(capped.writeInbound(request("/api/ingest?citekey=zz", chunked = true)))
    assert(Option(capped.readInbound[HttpRequest]()).isDefined)
    assert(capped.writeInbound(chunk(10)))
    assert(capped.readInbound[HttpContent]().release())
    assert(!capped.writeInbound(chunk(10)))
    val response = refused(capped)
    assertEquals(response.status, HttpResponseStatus.REQUEST_ENTITY_TOO_LARGE)
    assertEquals(response.headers.get(HttpHeaderNames.CONNECTION), "close")
    assertEquals(response.content.toString(UTF_8), """{"outcome":"usage"}""")
    assert(!capped.isOpen)
    assert(response.release())

  test("a declared length over the limit is refused before the request is passed on"):
    val capped = channel
    assert(!capped.writeInbound(request("/api/ingest", chunked = false)))
    assertEquals(refused(capped).status, HttpResponseStatus.REQUEST_ENTITY_TOO_LARGE)
    assert(!capped.isOpen)

  test("a body within the limit, and every request the routes do not name, pass untouched"):
    val capped = channel
    assert(capped.writeInbound(request("/api/ingest", chunked = true)))
    assert(capped.writeInbound(chunk(8)))
    assert(capped.writeInbound(DefaultLastHttpContent(Unpooled.wrappedBuffer(Array.fill(8)(1.toByte)))))
    assert(capped.writeInbound(request("/api/sources", chunked = true)))
    assert(capped.writeInbound(chunk(64)))
    assert(capped.writeInbound(request("/api/ingest", chunked = true)))
    assert(capped.writeInbound(chunk(16)))
    assert(Option(capped.readOutbound[Object]()).isEmpty)
    assert(capped.isOpen)
    assert(capped.finishAndReleaseAll())

  test("once the server has answered, a body that passes the limit only closes the connection"):
    val capped = channel
    assert(capped.writeInbound(request("/api/ingest", chunked = true)))
    assert(Option(capped.readInbound[HttpRequest]()).isDefined)
    assert(capped.writeOutbound(DefaultFullHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.CONFLICT)))
    assert(capped.readOutbound[FullHttpResponse]().release())
    assert(!capped.writeInbound(chunk(17)))
    assert(Option(capped.readOutbound[Object]()).isEmpty)
    assert(!capped.isOpen)

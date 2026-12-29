package com.histmersion
package server

import util.runtime.Scope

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
import sttp.client4.{basicRequest, DefaultSyncBackend}
import sttp.model.Uri
import sttp.tapir.{endpoint, inputStreamBody, path, query, stringBody, stringToPath}
import sttp.tapir.server.netty.NettyConfig
import sttp.tapir.server.netty.sync.{NettySyncServer, NettySyncServerOptions}

import java.io.InputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.time.Duration as Pause
import java.util.Arrays
import java.util.concurrent.{CountDownLatch, TimeUnit}
import java.util.concurrent.atomic.AtomicLong

import scala.concurrent.duration.Duration

final class BodyCapSuite extends FunSuite:
  override def munitTimeout: Duration = Duration(3, "min")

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

  test("an upload route reads its body only as it is asked for, and the connection reads freely again after it"):
    val paced = channel
    assert(paced.config.isAutoRead)
    assert(paced.writeInbound(request("/api/ingest", chunked = true)))
    assert(!paced.config.isAutoRead, "the body of an upload must be read on demand")
    assert(paced.writeInbound(chunk(8)))
    assert(!paced.config.isAutoRead)
    assert(paced.writeInbound(DefaultLastHttpContent(Unpooled.wrappedBuffer(Array.fill(8)(1.toByte)))))
    assert(paced.config.isAutoRead)
    val free = EmbeddedChannel(BodyCap(Vector(upload, BodyCap.Route.everything(limit, refusal))))
    assert(free.writeInbound(request("/api/sources", chunked = true)))
    assert(free.config.isAutoRead)
    assert(paced.finishAndReleaseAll())
    assert(free.finishAndReleaseAll())

  test("a streamed upload several times larger than what the server keeps in memory is held back, then read whole"):
    val total = 256L * 1024 * 1024
    val started = CountDownLatch(1)
    val release = CountDownLatch(1)
    val imported = endpoint.post
      .in("api" / "bundle" / "import")
      .in(inputStreamBody)
      .out(stringBody)
      .handleSuccess { (stream: InputStream) =>
        val first = stream.readNBytes(1 << 20).length.toLong
        started.countDown()
        val _ = release.await(60, TimeUnit.SECONDS)
        val buffer = new Array[Byte](1 << 16)
        var read = first
        var count = stream.read(buffer)
        while count >= 0 do
          read += count
          count = stream.read(buffer)
        read.toString
      }
    val routes = Vector(BodyCap.Route.of(imported.endpoint, Composition.BodyLimit.streamed, refusal))
    val config =
      NettyConfig.default.eventLoopConfig(NettyConfig.EventLoopConfig.nio).initPipeline(BodyCap.installed(routes))
    val server = NettySyncServer(NettySyncServerOptions.default, config).host("127.0.0.1").port(0).addEndpoint(imported)
    Scope.supervised {
      val binding = summon[Scope].lending(server.start())
      try
        val body = BodyCapSuite.Generated(total)
        val client = DefaultSyncBackend()
        val answer = Scope.fork(
          basicRequest
            .post(Uri.unsafeParse(s"http://127.0.0.1:${binding.port.toString}/api/bundle/import"))
            .body(body)
            .readTimeout(Duration(120, "s"))
            .send(client)
        )
        assert(started.await(30, TimeUnit.SECONDS), "the handler never started reading")
        Scope.sleep(Pause.ofSeconds(3))
        val heldBack = body.sent.get()
        release.countDown()
        val response = answer.join()
        client.close()
        assertEquals(response.code.code, 200)
        assertEquals(response.body, Right(total.toString))
        assert(heldBack < 48L * 1024 * 1024, s"the server took ${heldBack.toString} bytes it had not been asked for")
      finally binding.stop()
    }

  test("once the server has answered, a body that passes the limit only closes the connection"):
    val capped = channel
    assert(capped.writeInbound(request("/api/ingest", chunked = true)))
    assert(Option(capped.readInbound[HttpRequest]()).isDefined)
    assert(capped.writeOutbound(DefaultFullHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.CONFLICT)))
    assert(capped.readOutbound[FullHttpResponse]().release())
    assert(!capped.writeInbound(chunk(17)))
    assert(Option(capped.readOutbound[Object]()).isEmpty)
    assert(!capped.isOpen)

object BodyCapSuite:
  final class Generated(total: Long) extends InputStream:
    val sent: AtomicLong = AtomicLong(0L)

    override def read(): Int =
      if sent.get() >= total then -1
      else
        val _ = sent.incrementAndGet()
        1

    override def read(into: Array[Byte], offset: Int, length: Int): Int =
      val left = total - sent.get()
      if left <= 0L then -1
      else
        val count = Math.min(left, length.toLong).toInt
        Arrays.fill(into, offset, offset + count, 1.toByte)
        val _ = sent.addAndGet(count.toLong)
        count

package com.histmersion.util.http

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.storage.Files
import com.sun.net.httpserver.HttpServer
import hearth.kindlings.optics.syntax.*
import java.io.IOException
import java.net.{InetAddress, InetSocketAddress}
import java.time.Duration
import munit.FunSuite

final class PinnedTimeoutSuite extends FunSuite:
  private enum Delay derives CanEqual:
    case Headers, Body

  private val client = Client(
    Client.Agent("histmersion-timeout-test"),
    Client.Seconds(5L),
    Client.Seconds(5L),
    Client.Streaming(Client.ChunkBytes(1024L), Client.HeadBytes(4096L))
  )
  private val loopback = Address.of(Vector[Byte](127, 0, 0, 1))

  private def delayed[A](delay: Delay)(run: Url => A): A =
    val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress, 0), 0)
    server.createContext(
      "/delayed",
      exchange =>
        try
          if delay == Delay.Body then
            exchange.sendResponseHeaders(200, 2L)
            exchange.getResponseBody.flush()
          Thread.sleep(Duration.ofMillis(1500L))
          if delay == Delay.Headers then exchange.sendResponseHeaders(200, 2L)
          exchange.getResponseBody.write(Array[Byte](111, 107))
        catch case _: IOException => ()
        finally exchange.close()
    )
    server.start()
    try run(Url.of(s"http://pinned.zq.example:${server.getAddress.getPort.toString}/delayed"))
    finally server.stop(0)

  test("a pinned download honors its request timeout while waiting for headers"):
    delayed(Delay.Headers) { url =>
      val request = Request.get(url).modify(_.timeout).setTo(Some(Client.Seconds(1L)))
      val result = Http.open(client)(summon[Http].download(request, loopback, Response.Largest(1024L)))
      assert(result.isLeft)
    }

  test("a pinned stream honors its request timeout while waiting for body bytes"):
    delayed(Delay.Body) { url =>
      val request = Request.get(url).modify(_.timeout).setTo(Some(Client.Seconds(1L)))
      val consumer = new Response.Consumer:
        def consume(head: Response, chunks: Files.Chunks^): Either[Problems, Unit] =
          chunks.next().map { content =>
            assertEquals(head.status, Status(200))
            assertEquals(content.map(_.text), Some("ok"))
          }
      val result = Http.open(client)(summon[Http].stream(request, loopback, Response.Largest(1024L), consumer))
      assert(result.isLeft)
    }

  test("an absent request timeout retains the client's read timeout"):
    delayed(Delay.Headers) { url =>
      val result = Http.open(client)(summon[Http].download(Request.get(url), loopback, Response.Largest(1024L)))
      assertEquals(result.map(_.body.text), Right("ok"))
    }

  test("a large request timeout remains a positive bounded socket timeout"):
    delayed(Delay.Headers) { url =>
      val request = Request.get(url).modify(_.timeout).setTo(Some(Client.Seconds(Long.MaxValue)))
      val result = Http.open(client)(summon[Http].download(request, loopback, Response.Largest(1024L)))
      assertEquals(result.map(_.body.text), Right("ok"))
    }

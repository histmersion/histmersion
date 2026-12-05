package com.histmersion.util.http

import com.histmersion.domain.kernel.problem.Problem
import com.histmersion.kernel.Secret
import com.histmersion.util.storage.Content
import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.net.{InetAddress, InetSocketAddress}
import java.util.concurrent.{CountDownLatch, TimeUnit}
import munit.FunSuite

final class HttpSuite extends FunSuite:
  private val client = Client(Client.Agent("histmersion-test"), Client.Seconds(5L), Client.Seconds(5L))

  private val server = FunFixture[Url](
    setup = _ =>
      val started = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress, 0), 0)
      started.createContext(
        "/",
        exchange =>
          val agent = Option(exchange.getRequestHeaders.getFirst("User-Agent")).getOrElse("none")
          val sent = String(exchange.getRequestBody.readAllBytes(), "UTF-8")
          val key = Option(exchange.getRequestHeaders.getFirst("X-Key")).getOrElse("unsigned")
          val reply = s"${exchange.getRequestMethod} $agent $key $sent".getBytes("UTF-8")
          exchange.getResponseHeaders.add("X-Seen", "yes")
          exchange.sendResponseHeaders(if exchange.getRequestURI.getPath == "/missing" then 404 else 200, reply.length)
          exchange.getResponseBody.write(reply)
          exchange.close()
      )
      started.createContext(
        "/endless",
        exchange =>
          val block = Array.fill[Byte](65536)(1)
          exchange.sendResponseHeaders(200, 0L)
          try Iterator.continually(exchange.getResponseBody.write(block)).foreach(identity)
          catch case _: IOException => ()
      )
      started.start()
      Url.of(s"http://127.0.0.1:${started.getAddress.getPort.toString}")
    ,
    teardown = _ => ()
  )

  server.test("a request reaches the server with the client's user agent, and the answer comes back whole"): base =>
    val answer = Http.open(client)(
      summon[Http].send(
        Request(Method.Post, Url.of(s"$base/echo"), Vector.empty, Vector.empty, Some(Content.utf8("body")))
      )
    )
    assertEquals(answer.map(_.status.family), Right(Status.Family.Success))
    assertEquals(answer.map(_.body.text), Right("POST histmersion-test unsigned body"))
    assertEquals(answer.map(_.header(Header.Name("x-seen"))), Right(Some(Header.Value("yes"))))

  server.test("a hidden header leaves with the request, its secret revealed only on the wire"): base =>
    val key = Header.Hidden(Header.Name("X-Key"), Secret(Header.Value("zq-secret")))
    val answer = Http.open(client)(
      summon[Http].send(Request(Method.Get, Url.of(s"$base/echo"), Vector.empty, Vector(key), None))
    )
    assertEquals(answer.map(_.body.text), Right("GET histmersion-test zq-secret "))
    assert(!key.toString.contains("zq-secret"))

  server.test("an error status is an answer, not a problem"): base =>
    val answer = Http.open(client)(summon[Http].send(Request.get(Url.of(s"$base/missing"))))
    assertEquals(answer.map(_.status.family), Right(Status.Family.ClientError))

  server.test("a download within its limit comes back whole"): base =>
    val answer = Http.open(client)(summon[Http].download(Request.get(Url.of(s"$base/echo")), Response.Largest(64L)))
    assertEquals(answer.map(_.body.text), Right("GET histmersion-test unsigned "))
    assertEquals(answer.map(_.header(Header.Name("x-seen"))), Right(Some(Header.Value("yes"))))

  server.test("a download stops reading at its limit: an endless body is oversized, not awaited"): base =>
    val answer =
      Http.open(client)(summon[Http].download(Request.get(Url.of(s"$base/endless")), Response.Largest(1048576L)))
    assertEquals(answer.left.map(_.head), Left(HttpProblem.Oversized(Url.of(s"$base/endless"))))

  server.test("a download one byte over its limit is oversized"): base =>
    val answer = Http.open(client)(summon[Http].download(Request.get(Url.of(s"$base/echo")), Response.Largest(29L)))
    assertEquals(answer.left.map(_.head), Left(HttpProblem.Oversized(Url.of(s"$base/echo"))))

  test("a scripted download is held to its limit as a real one is"):
    val scripted = Http.scripted(_ => Right(Response(Status(200), Vector.empty, Content.utf8("four"))))
    assertEquals(
      scripted.download(Request.get(Url("https://example.org")), Response.Largest(4L)).map(_.body.text),
      Right("four")
    )
    assertEquals(
      scripted.download(Request.get(Url("https://example.org")), Response.Largest(3L)).left.map(_.head),
      Left(HttpProblem.Oversized(Url("https://example.org")))
    )

  test("an unreachable host and a malformed URL are problems naming the URL"):
    val outcomes = Http.open(client) {
      List(Url("http://127.0.0.1:1/"), Url("not a url")).map(url => summon[Http].send(Request.get(url)))
    }
    val problems: List[Option[Problem]] = outcomes.map(_.left.toOption.map(_.head))
    assert(problems.head.exists {
      case HttpProblem.Unreachable(url, _) => url == Url("http://127.0.0.1:1/")
      case _                               => false
    })
    assertEquals(problems(1), Some(HttpProblem.Malformed(Url("not a url"))))

  test("a scripted twin answers from its script"):
    val scripted = Http.scripted(request => Right(Response(Status(204), request.headers, Content.utf8(""))))
    assertEquals(scripted.send(Request.get(Url("https://example.org"))).map(_.status), Right(Status(204)))

  test("a request's shorter timeout is enforced and names its budget"):
    val release = CountDownLatch(1)
    val started = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress, 0), 0)
    started.createContext(
      "/",
      exchange =>
        val _ = release.await(5L, TimeUnit.SECONDS)
        exchange.close()
    )
    started.start()
    val url = Url.of(s"http://127.0.0.1:${started.getAddress.getPort.toString}/")
    try
      val result =
        Http.open(client)(
          summon[Http].send(Request(Method.Get, url, Vector.empty, Vector.empty, None, Some(Client.Seconds(1L))))
        )
      assertEquals(result.left.toOption.map(_.head), Some(HttpProblem.TimedOut(url, Client.Seconds(1L))))
    finally
      release.countDown()
      started.stop(0)

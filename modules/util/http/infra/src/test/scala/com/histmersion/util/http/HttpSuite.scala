package com.histmersion
package util.http

import domain.kernel.problem.Problem
import kernel.Secret
import util.http.fixtures.Loopback
import util.nonempty.NonEmptyVector
import util.storage.Content

import munit.FunSuite

import java.util.concurrent.{CountDownLatch, TimeUnit}

final class HttpSuite extends FunSuite:
  private val client = Client(
    Client.Agent("histmersion-test"),
    Client.Seconds(5L),
    Client.Seconds(5L),
    Client.Streaming(Client.ChunkBytes(65536), Client.HeadBytes(65536L))
  )

  private val server = FunFixture[Loopback](
    setup = _ =>
      Loopback.start(
        Loopback.Route(
          "/",
          exchange =>
            val agent = Option(exchange.getRequestHeaders.getFirst("User-Agent")).getOrElse("none")
            val sent = String(exchange.getRequestBody.readAllBytes(), "UTF-8")
            val key = Option(exchange.getRequestHeaders.getFirst("X-Key")).getOrElse("unsigned")
            val reply = s"${exchange.getRequestMethod} $agent $key $sent".getBytes("UTF-8")
            exchange.getResponseHeaders.add("X-Seen", "yes")
            exchange.sendResponseHeaders(
              if exchange.getRequestURI.getPath == "/missing" then 404 else 200,
              reply.length
            )
            exchange.getResponseBody.write(reply)
            exchange.close()
        ),
        Loopback.Route(
          "/query",
          exchange =>
            val reply = Option(exchange.getRequestURI.getRawQuery).getOrElse("none").getBytes("UTF-8")
            exchange.sendResponseHeaders(200, reply.length.toLong)
            exchange.getResponseBody.write(reply)
            exchange.close()
        ),
        Loopback.Route(
          "/upgrade",
          exchange =>
            val asked = Option(exchange.getRequestHeaders.getFirst("Upgrade")).getOrElse("none")
            val reply = s"${exchange.getProtocol} $asked".getBytes("UTF-8")
            exchange.sendResponseHeaders(200, reply.length.toLong)
            exchange.getResponseBody.write(reply)
            exchange.close()
        )
      ),
    teardown = _.stop()
  )

  private def at(server: Loopback, path: String): Url = server.url(host = "127.0.0.1", path = path)

  server.test("a request reaches the server with the client's user agent, and the answer comes back whole"): base =>
    val answer = Http.open(client)(
      summon[Http].send(
        Request(Method.Post, at(base, "/echo"), Vector.empty, Vector.empty, Some(Content.utf8("body")))
      )
    )
    assertEquals(answer.map(_.status.family), Right(Status.Family.Success))
    assertEquals(answer.map(_.body.text), Right("POST histmersion-test unsigned body"))
    assertEquals(answer.map(_.header(Header.Name("x-seen"))), Right(Some(Header.Value("yes"))))

  server.test("a hidden header leaves with the request, its secret revealed only on the wire"): base =>
    val key = Header.Hidden(Header.Name("X-Key"), Secret(Header.Value("zq-secret")))
    val answer = Http.open(client)(
      summon[Http].send(Request(Method.Get, at(base, "/echo"), Vector.empty, Vector(key), None))
    )
    assertEquals(answer.map(_.body.text), Right("GET histmersion-test zq-secret "))
    assert(!key.toString.contains("zq-secret"))

  server.test("a hidden query parameter is added to the URL's query only on the wire, encoded"): base =>
    val key = Request.Parameter(Request.Parameter.Name("key"), Secret(Request.Parameter.Value("zq-secret&1")))
    val url = Url.of(s"${at(base, "/query").text}?q=a")
    val request = Request(Method.Get, url, Vector.empty, Vector.empty, None, parameters = Vector(key))
    val answer = Http.open(client)(summon[Http].send(request))
    assertEquals(answer.map(_.body.text), Right("q=a&key=zq-secret%261"))
    assert(!request.toString.contains("zq-secret"))
    assertEquals(request.url, url)
    val pinned = Http.open(client)(
      summon[Http].download(request, Address.of(Vector[Byte](127, 0, 0, 1)), Response.Largest(1024L))
    )
    assertEquals(pinned.map(_.body.text), Right("q=a&key=zq-secret%261"))

  server.test("requests speak HTTP/1.1 and never ask to upgrade to HTTP/2"): base =>
    val answer = Http.open(client)(summon[Http].send(Request.get(at(base, "/upgrade"))))
    assertEquals(answer.map(_.body.text), Right("HTTP/1.1 none"))

  server.test("an error status is an answer, not a problem"): base =>
    val answer = Http.open(client)(summon[Http].send(Request.get(at(base, "/missing"))))
    assertEquals(answer.map(_.status.family), Right(Status.Family.ClientError))

  test("a scripted download is held to its limit as a real one is, and sees the address it was pinned to"):
    val public = Address.of(Vector[Byte](93, 1, 2, 3))
    val scripted = Http.scripted(
      _ => Left(NonEmptyVector.one(HttpProblem.Malformed(Url("https://example.org")))),
      _ => Right(Vector(public)),
      (_, at, _) => Right(Response(Status(200), Vector.empty, Content.utf8(if at == public then "four" else "else")))
    )
    assertEquals(
      scripted.download(Request.get(Url("https://example.org")), public, Response.Largest(4L)).map(_.body.text),
      Right("four")
    )
    assertEquals(
      scripted.download(Request.get(Url("https://example.org")), public, Response.Largest(3L)).left.map(_.head),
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
    val held = Loopback.Route(
      "/",
      exchange =>
        val _ = release.await(5L, TimeUnit.SECONDS)
        exchange.close()
    )
    Loopback.served(held) { server =>
      val url = at(server, "/")
      try
        val result =
          Http.open(client)(
            summon[Http].send(Request(Method.Get, url, Vector.empty, Vector.empty, None, Some(Client.Seconds(1L))))
          )
        assertEquals(result.left.toOption.map(_.head), Some(HttpProblem.TimedOut(url, Client.Seconds(1L))))
      finally release.countDown()
    }

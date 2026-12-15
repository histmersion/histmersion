package com.histmersion
package util.http

import domain.kernel.problem.Problems
import util.storage.{Content, Files}

import com.sun.net.httpserver.{HttpExchange, HttpsConfigurator, HttpServer, HttpsExchange, HttpsServer}
import munit.FunSuite

import java.io.{ByteArrayInputStream, ByteArrayOutputStream, EOFException, IOException}
import java.net.{InetAddress, InetSocketAddress, ProtocolException}
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.{ExtendedSSLSession, KeyManagerFactory, SNIHostName, SSLContext, TrustManagerFactory}

import scala.jdk.CollectionConverters.*
import scala.util.Using

final class PinnedSuite extends FunSuite:
  private val client = Client(
    Client.Agent("histmersion-test"),
    Client.Seconds(5L),
    Client.Seconds(5L),
    Client.Streaming(Client.ChunkBytes(65536), Client.HeadBytes(65536L))
  )
  private val loopback = Address.of(Vector[Byte](127, 0, 0, 1))
  private val storeSecret = "changeit".toCharArray

  private def store: KeyStore =
    val loaded = KeyStore.getInstance("PKCS12")
    Using.resource(getClass.getResourceAsStream("/pinned-tls.p12"))(stream => loaded.load(stream, storeSecret))
    loaded

  private def serving: SSLContext =
    val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm)
    keys.init(store, storeSecret)
    val context = SSLContext.getInstance("TLS")
    context.init(keys.getKeyManagers, null, null)
    context

  private def trusting: SSLContext =
    val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm)
    trust.init(store)
    val context = SSLContext.getInstance("TLS")
    context.init(null, trust.getTrustManagers, null)
    context

  private def reply(exchange: HttpExchange, text: String): Unit =
    val bytes = text.getBytes(StandardCharsets.UTF_8)
    exchange.sendResponseHeaders(200, bytes.length.toLong)
    exchange.getResponseBody.write(bytes)
    exchange.close()

  private val plain = FunFixture[Int](
    setup = _ =>
      val started = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress, 0), 0)
      started.createContext(
        "/host",
        exchange =>
          val headers = exchange.getRequestHeaders
          reply(exchange, s"${headers.getFirst("Host")} ${headers.getFirst("User-Agent")}")
      )
      started.createContext(
        "/chunked",
        exchange =>
          exchange.sendResponseHeaders(200, 0L)
          exchange.getResponseBody.write("abc".getBytes(StandardCharsets.UTF_8))
          exchange.getResponseBody.flush()
          exchange.getResponseBody.write("def".getBytes(StandardCharsets.UTF_8))
          exchange.close()
      )
      started.createContext("/sized", exchange => reply(exchange, "x" * 2000))
      started.createContext(
        "/endless",
        exchange =>
          val block = Array.fill[Byte](8192)(1)
          exchange.sendResponseHeaders(200, 0L)
          try Iterator.continually(exchange.getResponseBody.write(block)).foreach(identity)
          catch case _: IOException => ()
      )
      started.start()
      started.getAddress.getPort
    ,
    teardown = _ => ()
  )

  private val secure = FunFixture[Int](
    setup = _ =>
      val started = HttpsServer.create(InetSocketAddress(InetAddress.getLoopbackAddress, 0), 0)
      started.setHttpsConfigurator(HttpsConfigurator(serving))
      started.createContext(
        "/sni",
        exchange =>
          val names = exchange match
            case tls: HttpsExchange =>
              tls.getSSLSession match
                case extended: ExtendedSSLSession =>
                  extended.getRequestedServerNames.asScala.collect { case name: SNIHostName => name.getAsciiName }
                case _ => Nil
            case _ => Nil
          reply(exchange, names.mkString(","))
      )
      started.start()
      started.getAddress.getPort
    ,
    teardown = _ => ()
  )

  private def downloaded(url: Url, largest: Response.Largest, tls: SSLContext = trusting) =
    Http.open(client, tls.getSocketFactory)(summon[Http].download(Request.get(url), loopback, largest))

  plain.test("a download connects to the address it was given and names the URL's host, never resolving it"): port =>
    val answer = downloaded(Url.of(s"http://pinned.zq.example:${port.toString}/host"), Response.Largest(1024L))
    assertEquals(answer.map(_.body.text), Right(s"pinned.zq.example:${port.toString} histmersion-test"))

  plain.test("a chunked answer is read whole"): port =>
    val answer = downloaded(Url.of(s"http://pinned.zq.example:${port.toString}/chunked"), Response.Largest(1024L))
    assertEquals(answer.map(_.body.text), Right("abcdef"))

  plain.test("an answer of the limit's size is read; one byte over is oversized, by its length"): port =>
    val url = Url.of(s"http://pinned.zq.example:${port.toString}/sized")
    assertEquals(downloaded(url, Response.Largest(2000L)).map(_.body.size), Right(2000L))
    assertEquals(downloaded(url, Response.Largest(1999L)).left.map(_.head), Left(HttpProblem.Oversized(url)))

  plain.test("an endless body stops at the limit: oversized, not awaited"): port =>
    val url = Url.of(s"http://pinned.zq.example:${port.toString}/endless")
    assertEquals(downloaded(url, Response.Largest(1048576L)).left.map(_.head), Left(HttpProblem.Oversized(url)))

  test("a header that would break the request's head is malformed, and nothing is sent"):
    val url = Url.of("http://pinned.zq.example:1/")
    val injected = Request(
      Method.Get,
      url,
      Vector(Header(Header.Name("X-Note"), Header.Value("a\r\nHost: elsewhere"))),
      Vector.empty,
      None
    )
    val clashing = Request(Method.Get, url, Vector(Header(Header.Name("host"), Header.Value("b"))), Vector.empty, None)
    val answers = Http.open(client, trusting.getSocketFactory) {
      Vector(injected, clashing).map(request => summon[Http].download(request, loopback, Response.Largest(1024L)))
    }
    assertEquals(answers.map(_.left.map(_.head)), Vector.fill(2)(Left(HttpProblem.Malformed(url))))

  secure.test("over TLS the pinned connection names the host for SNI and checks the certificate against it"): port =>
    val answer = downloaded(Url.of(s"https://pinned.zq.example:${port.toString}/sni"), Response.Largest(1024L))
    assertEquals(answer.map(_.body.text), Right("pinned.zq.example"))

  secure.test("a certificate for another name, or one not trusted, is unreachable"): port =>
    val elsewhere = Url.of(s"https://other.zq.example:${port.toString}/sni")
    val untrusted = Url.of(s"https://pinned.zq.example:${port.toString}/sni")
    def unreachable(answer: Either[Problems, Response]): Boolean =
      answer.left.exists(_.head match
        case HttpProblem.Unreachable(_, _) => true
        case _                             => false)
    assert(unreachable(downloaded(elsewhere, Response.Largest(1024L))))
    assert(unreachable(downloaded(untrusted, Response.Largest(1024L), SSLContext.getDefault)))

  private def read(text: String, method: Method = Method.Get, room: Long = 1024L): Option[Response] =
    Pinned.answer(ByteArrayInputStream(text.getBytes(StandardCharsets.ISO_8859_1)), method, room)

  test("interim answers are skipped; chunk extensions and trailers are read past"):
    val answer = read(
      "HTTP/1.1 100 Continue\r\n\r\nHTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\nX-Seen: yes\r\n\r\n" +
        "3;note=1\r\nabc\r\n2\r\nde\r\n0\r\nX-Trailer: t\r\n\r\n"
    )
    assertEquals(answer.map(_.status), Some(Status(200)))
    assertEquals(answer.map(_.body.text), Some("abcde"))
    assertEquals(answer.flatMap(_.header(Header.Name("x-seen"))), Some(Header.Value("yes")))

  test("a head, a length or a chunk larger than the room is no answer"):
    assertEquals(read("HTTP/1.1 200 OK\r\nX-Long: " + "y" * 2048 + "\r\n\r\n"), None)
    assertEquals(read("HTTP/1.1 200 OK\r\nContent-Length: 2000\r\n\r\n"), None)
    assertEquals(read("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n800\r\n"), None)
    assertEquals(read("HTTP/1.1 200 OK\r\n\r\n" + "z" * 1025), None)
    assertEquals(read("HTTP/1.1 200 OK\r\n\r\n" + "z" * 1024).map(_.body.size), Some(1024L))

  test("a HEAD answer, a 204 and a 304 have no body whatever their length says"):
    val head = "HTTP/1.1 200 OK\r\nContent-Length: 10\r\n\r\n"
    assertEquals(read(head, Method.Head).map(_.body.size), Some(0L))
    assertEquals(read("HTTP/1.1 204 No Content\r\n\r\n").map(_.body.size), Some(0L))
    assertEquals(read("HTTP/1.1 304 Not Modified\r\nContent-Length: 10\r\n\r\n").map(_.body.size), Some(0L))

  test("a malformed or cut answer is a fault, not an answer"):
    val _ = intercept[ProtocolException](read("HTTP/2 200\r\n\r\n"))
    val _ = intercept[ProtocolException](read("HTTP/1.1 200 OK\r\nContent-Length: 1\r\nContent-Length: 2\r\n\r\n"))
    val _ = intercept[ProtocolException](read("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\nzz\r\n"))
    val _ = intercept[EOFException](read("HTTP/1.1 200 OK\r\nContent-Length: 5\r\n\r\nab"))
    val _ = intercept[EOFException](read("HTTP/1.1 200 OK\r\n"))
    assertEquals(read("HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nab").map(_.body.text), Some("ab"))

  plain.test("streaming delivers a body in configured chunks and leaves no body in the head"): port =>
    val bytes = AtomicLong(0L)
    val biggest = AtomicLong(0L)
    val consumer = new Response.Consumer:
      def consume(head: Response, chunks: Files.Chunks^): Either[Problems, Unit] =
        assertEquals(head.body.size, 0L)
        var result: Either[Problems, Unit] = Right(())
        var ended = false
        while !ended && result.isRight do
          chunks.next() match
            case Left(problems)       => result = Left(problems)
            case Right(None)          => ended = true
            case Right(Some(content)) =>
              val _ = bytes.addAndGet(content.size)
              val _ = biggest.updateAndGet(_.max(content.size))
        result
    val small = Client(
      client.agent,
      connectTimeout = client.connectTimeout,
      readTimeout = client.readTimeout,
      Client.Streaming(Client.ChunkBytes(17), Client.HeadBytes(4096L))
    )
    val result = Http.open(small)(
      summon[Http].stream(
        Request.get(Url.of(s"http://pinned.zq.example:${port.toString}/sized")),
        loopback,
        Response.Largest(2000L),
        consumer
      )
    )
    assertEquals(result, Right(()))
    assertEquals(bytes.get(), 2000L)
    assertEquals(biggest.get(), 17L)

  test("streaming decodes HTTP chunks and trailers with bounded reads"):
    val content = ByteArrayOutputStream()
    val consumer = new Response.Consumer:
      def consume(head: Response, chunks: Files.Chunks^): Either[Problems, Unit] =
        assertEquals(head.status, Status(200))
        var result: Either[Problems, Unit] = Right(())
        var ended = false
        while !ended && result.isRight do
          chunks.next() match
            case Left(problems)    => result = Left(problems)
            case Right(None)       => ended = true
            case Right(Some(part)) => content.write(Array.from(part.toBytes))
        result
    val request = Request.get(Url("https://stream.test/archive"))
    val wire =
      "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n3;foo=bar\r\nabc\r\n3\r\ndef\r\n0\r\nX-End: yes\r\n\r\n"
    val result = Pinned.streamAnswer(
      ByteArrayInputStream(wire.getBytes(StandardCharsets.ISO_8859_1)),
      request,
      Response.Largest(6L),
      client.streaming,
      consumer
    )
    assertEquals(result, Right(()))
    assertEquals(Content.of(IArray.unsafeFromArray(content.toByteArray)).text, "abcdef")

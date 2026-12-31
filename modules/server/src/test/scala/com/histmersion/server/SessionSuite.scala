package com.histmersion
package server

import api.kernel.SessionToken
import domain.kernel.principal.Principal
import kernel.Secret
import util.runtime.{Live, Scope}
import util.settings.Access

import munit.FunSuite
import sttp.client4.{basicRequest, DefaultSyncBackend, Response, UriContext}
import sttp.model.HeaderNames
import sttp.tapir.server.netty.sync.NettySyncServer

import java.time.{Clock, Instant}
import java.time.ZoneOffset.UTC

final class SessionSuite extends FunSuite:
  private val reference =
    """histmersion {
      |  server {
      |    port = 8000
      |  }
      |}
      |""".stripMargin

  private val lifetime = SessionKey.Lifetime(24L)

  private def keyAt(secret: String, at: Instant): SessionKey =
    new SessionKey(
      SessionKey.Material.of(secret),
      () => SessionKey.Material.of("a nonce"),
      Clock.fixed(at, UTC),
      lifetime
    )

  private val issuedAt = Instant.parse("2026-12-23T10:00:00Z")

  private val key = keyAt("a secret", issuedAt)

  test("an issued session opens as the local principal; one signed with another secret does not"):
    val issued = key.issued(SessionKey.Material.of("first"))
    assertEquals(key.open(issued.cookie), Some(Principal.Local))
    val other = keyAt("another secret", issuedAt)
    assertEquals(other.open(issued.cookie), None)
    assertEquals(key.open(SessionKey.Cookie.of("local.Zmlyc3Q.forged")), None)
    assertEquals(key.open(SessionKey.Cookie.of("person.Zmlyc3Q")), None)

  test("a session expires after its lifetime, and one issued in the future does not open"):
    val issued = key.issued(SessionKey.Material.of("first"))
    assertEquals(keyAt("a secret", issuedAt.plusSeconds(23L * 3600L)).open(issued.cookie), Some(Principal.Local))
    assertEquals(keyAt("a secret", issuedAt.plusSeconds(24L * 3600L)).open(issued.cookie), None)
    assertEquals(keyAt("a secret", issuedAt.minusSeconds(3600L)).open(issued.cookie), None)

  test("a session's token proves that session and no other"):
    val first = key.issued(SessionKey.Material.of("first"))
    val second = key.issued(SessionKey.Material.of("second"))
    assert(key.proves(first.cookie, first.token))
    assert(!key.proves(first.cookie, second.token))
    assert(SessionToken.read(SessionToken.written(first.token)).isDefined)

  test("the session cookie is HttpOnly, SameSite=Strict, ends with its lifetime, and is Secure only over https"):
    val issued = key.issued(SessionKey.Material.of("first"))
    val plain = ServerAuthentication.Opened(issued, secure = false).setCookie
    assertEquals(
      plain,
      s"histmersion-session=${SessionKey.Cookie.text(issued.cookie)}; Path=/; Max-Age=86400; HttpOnly; SameSite=Strict"
    )
    assert(ServerAuthentication.Opened(issued, secure = true).setCookie.endsWith("; SameSite=Strict; Secure"))

  private def loopback: Access.Network = Access.Written("127.0.0.0/8").network.getOrElse(fail("no network"))

  final private case class Seen(
      opened: Option[String],
      token: String,
      refused: Int,
      read: Int,
      unproven: (Int, String),
      proven: Int,
      stale: (Int, String)
  )

  private def body(answer: Response[Either[String, String]]): String = answer.body.fold(identity, identity)

  test("a keyed request opens the page with a session; the session then reads, and writes only with its token"):
    val composition = TestComposition(
      reference,
      trusted = Vector.empty,
      trustedAs = TestComposition.owner,
      keyed = TestComposition.Keyed(Vector(loopback), Some(Secret(Access.Written("sesame"))))
    ).composition
    val page = WebPage(
      """<meta content="{{session}}">""",
      getClass.getClassLoader,
      TestComposition.build,
      composition.authentication,
      WebPageSuite.tiles,
      Live.fixed(PageTheme.System)
    )
    val write =
      """{"changes":[{"key":"histmersion.server.port","value":"8001"}],"literalConsent":false,"reload":false}"""
    val options = composition.options
    val endpoints = composition.endpoints.toList ++ page.endpoints
    val seen = Scope.supervised {
      val server = NettySyncServer(options).host("127.0.0.1").port(0)
      val binding = summon[Scope].lending(server.addEndpoints(endpoints).start())
      val backend = DefaultSyncBackend()
      val root = uri"http://127.0.0.1:${binding.port}"
      try
        val opened = basicRequest.get(root).header(HeaderNames.Authorization, "Bearer sesame").send(backend)
        val setCookie = opened.header(HeaderNames.SetCookie)
        val cookie = setCookie.map(_.takeWhile(_ != ';')).getOrElse(fail("the session set no cookie"))
        val token = body(opened).stripPrefix("""<meta content="""").stripSuffix("""">""")
        val settings = uri"$root/api/settings"
        Seen(
          opened = setCookie,
          token = token,
          refused = basicRequest.get(uri"$root/api/session").send(backend).code.code,
          read = basicRequest.get(uri"$root/api/session").header(HeaderNames.Cookie, cookie).send(backend).code.code,
          unproven = {
            val answer = basicRequest.post(settings).header(HeaderNames.Cookie, cookie).body(write).send(backend)
            (answer.code.code, body(answer))
          },
          proven = basicRequest
            .post(settings)
            .header(HeaderNames.Cookie, cookie)
            .header(SessionToken.header, token)
            .body(write)
            .send(backend)
            .code
            .code,
          stale = {
            val answer = basicRequest
              .post(settings)
              .header(HeaderNames.Cookie, "histmersion-session=local.bm9uY2U.stale")
              .header(SessionToken.header, token)
              .body(write)
              .send(backend)
            (answer.code.code, body(answer))
          }
        )
      finally backend.close()
    }
    assert(seen.opened.exists(_.endsWith("; Path=/; Max-Age=604800; HttpOnly; SameSite=Strict")), seen.opened.toString)
    assert(SessionToken.read(seen.token).isDefined, seen.token)
    assertEquals(seen.refused, 403)
    assertEquals(seen.read, 200)
    assertEquals(seen.unproven._1, 403, seen.unproven._2)
    assert(seen.unproven._2.contains(""""ForgedRequest""""), seen.unproven._2)
    assertEquals(seen.proven, 200)
    assertEquals(seen.stale._1, 403, seen.stale._2)
    assert(seen.stale._2.contains(""""StaleSession""""), seen.stale._2)

  final private case class Gate(
      bare: (Option[String], String),
      wrong: (Int, Option[String]),
      opened: (Int, Option[String]),
      resumed: (Option[String], String),
      session: Int,
      written: Int
  )

  test("a page the network needs the key for opens without a session; the key opens one, the page resumes it"):
    val composition = TestComposition(
      reference,
      trusted = Vector.empty,
      trustedAs = TestComposition.owner,
      keyed = TestComposition.Keyed(Vector(loopback), Some(Secret(Access.Written("sesame"))))
    ).composition
    val page = WebPage(
      """<meta content="{{session}}">""",
      getClass.getClassLoader,
      TestComposition.build,
      composition.authentication,
      WebPageSuite.tiles,
      Live.fixed(PageTheme.System)
    )
    val write =
      """{"changes":[{"key":"histmersion.server.port","value":"8001"}],"literalConsent":false,"reload":false}"""
    val options = composition.options
    val endpoints = composition.endpoints.toList ++ page.endpoints
    val seen = Scope.supervised {
      val server = NettySyncServer(options).host("127.0.0.1").port(0)
      val binding = summon[Scope].lending(server.addEndpoints(endpoints).start())
      val backend = DefaultSyncBackend()
      val root = uri"http://127.0.0.1:${binding.port}"
      def token(answer: Response[Either[String, String]]): String =
        body(answer).stripPrefix("""<meta content="""").stripSuffix("""">""")
      try
        val bare = basicRequest.get(root).send(backend)
        val wrong = basicRequest.post(uri"$root/session").header(HeaderNames.Authorization, "Bearer open").send(backend)
        val opened =
          basicRequest.post(uri"$root/session").header(HeaderNames.Authorization, "Bearer sesame").send(backend)
        val cookie =
          opened.header(HeaderNames.SetCookie).map(_.takeWhile(_ != ';')).getOrElse(fail("the session set no cookie"))
        val resumed = basicRequest.get(root).header(HeaderNames.Cookie, cookie).send(backend)
        Gate(
          bare = (bare.header(HeaderNames.SetCookie), token(bare)),
          wrong = (wrong.code.code, wrong.header(HeaderNames.SetCookie)),
          opened = (opened.code.code, opened.header(HeaderNames.SetCookie)),
          resumed = (resumed.header(HeaderNames.SetCookie), token(resumed)),
          session = basicRequest.get(uri"$root/api/session").header(HeaderNames.Cookie, cookie).send(backend).code.code,
          written = basicRequest
            .post(uri"$root/api/settings")
            .header(HeaderNames.Cookie, cookie)
            .header(SessionToken.header, token(resumed))
            .body(write)
            .send(backend)
            .code
            .code
        )
      finally backend.close()
    }
    assertEquals(seen.bare, (None, ""))
    assertEquals(seen.wrong, (403, None))
    assertEquals(seen.opened._1, 204)
    assert(
      seen.opened._2.exists(_.endsWith("; Path=/; Max-Age=604800; HttpOnly; SameSite=Strict")),
      seen.opened._2.toString
    )
    assertEquals(seen.resumed._1, None)
    assert(SessionToken.read(seen.resumed._2).isDefined, seen.resumed._2)
    assertEquals(seen.session, 200)
    assertEquals(seen.written, 200)

package com.histmersion
package util.plugins.guard

import domain.kernel.problem.{Fault, Problems}
import kernel.Secret
import plugin.api.{Credential, Http, Plugin, SecretVault, Settings, SourceFetcher}
import util.http.{Address, Client, Header, Http as Outbound, HttpProblem, Request, Response, Status, Url}
import util.nonempty.NonEmptyVector
import util.plugins.{Grants, Keyring, PluginSet}
import util.storage.Content

import munit.FunSuite

import java.util.concurrent.atomic.{AtomicInteger, AtomicReference}

final class GrantedHttpSuite extends FunSuite:
  private val grants = Grants(
    Vector(Url.Host("api.zq.example"), Url.Host("*.mirror.zq.example")),
    Vector.empty,
    Vector.empty,
    Vector.empty
  )
  private val plugin = Plugin.Info.Id("zq-granted")
  private val ok = Response(Status(200), Vector.empty, Content.utf8("zq body"))
  private val credential = Http.Header(
    Http.Header.Name("Authorization"),
    Http.Header.Value.Hidden(Credential(Credential.Setting("api-key")))
  )

  test("bounded rendition reads use the pinned downloader and reject oversized bodies"):
    val sent = AtomicReference(Vector.empty[Request])
    val calls = AtomicInteger(0)
    val transport = new GrantedHttp.Transport:
      def get(called: GrantedHttp.Getter^): Either[Problems, Response] =
        val _ = calls.incrementAndGet()
        called.get(Some(Client.Seconds(37L)))
    val outbound = Outbound.scripted(
      request => fail(s"unbounded request: ${request.url}"),
      _ => Right(Vector(Address.of(Vector[Byte](93, 1, 2, 3)))),
      (request, _, _) =>
        val _ = sent.updateAndGet(_ :+ request)
        Right(Response(Status(200), Vector.empty, Content.utf8("1234")))
    )
    val url = Http.Url("https://api.zq.example/image")
    assert(
      GrantedHttp(grants, keyring, outbound, Some(Response.Largest(4L)), transport = transport)
        .get(url, Vector(credential))
        .isRight
    )
    assert(
      GrantedHttp(grants, keyring, outbound, Some(Response.Largest(3L)), transport = transport)
        .get(url, Vector.empty)
        .isLeft
    )
    assert(
      GrantedHttp(grants, keyring, outbound, transport = transport)
        .get(Http.Url("https://denied.example/image"), Vector.empty)
        .isLeft
    )
    assertEquals(sent.get().size, 2)
    assertEquals(calls.get(), 2)
    assertEquals(sent.get().map(_.timeout), Vector.fill(2)(Some(Client.Seconds(37L))))
    assertEquals(sent.get().map(_.url), Vector.fill(2)(Url.lift.rewrapped(url)))
    assertEquals(sent.get().map(_.hidden.size), Vector(1, 0))

  test("bounded redirects check grants at every hop and never download an ungranted URL"):
    val sent = AtomicReference(Vector.empty[Request])
    val outbound = Outbound.scripted(
      request => fail(s"unbounded request: ${request.url}"),
      _ => Right(Vector(Address.of(Vector[Byte](93, 1, 2, 3)))),
      (request, _, _) =>
        val _ = sent.updateAndGet(_ :+ request)
        Right(
          Response(
            Status(302),
            Vector(Header(Header.Name("Location"), Header.Value("https://outside.example/image"))),
            Content.utf8("")
          )
        )
    )
    val answer = GrantedHttp(grants, keyring, outbound, Some(Response.Largest(4L)))
      .get(Http.Url("https://api.zq.example/image"), Vector.empty)
    assertEquals(answer, Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted)))
    assertEquals(sent.get().size, 1)

  private def keyring: Keyring =
    val settled = Keyring(plugin)
    settled.settle(
      PluginSet(
        Vector.empty,
        Vector.empty,
        Vector.empty,
        Map(PluginSet.Held(plugin, Credential.Setting("api-key")) -> Secret(SecretVault.Revealed("zq-key"))),
        Vector.empty
      )
    )
    settled

  test("media metadata can retain missing-response diagnostics without changing access failures"):
    val url = Http.Url("https://api.zq.example/object")
    Vector(Status(404), Status(410)).foreach { status =>
      val outbound = Outbound.scripted(_ => Right(Response(status, Vector.empty, Content.utf8("missing object"))))
      assertEquals(GrantedHttp(grants, keyring, outbound).get(url, Vector.empty), Left(Plugin.Failure.NotFound))
      val detailed = GrantedHttp(grants, keyring, outbound, diagnostics = GrantedHttp.Diagnostics.Missing)
      val found = detailed.get(url, Vector.empty).left.toOption.getOrElse(fail("expected a missing response"))
      found match
        case Plugin.Failure.Unreadable(reason) =>
          assertEquals(
            reason.plain,
            s"api.zq.example answered HTTP $status at https://api.zq.example/object — missing object"
          )
        case Plugin.Failure.Unreachable | Plugin.Failure.RateLimited(_, _) | Plugin.Failure.Refused(_) |
            Plugin.Failure.NotFound | Plugin.Failure.Invalid(_) | Plugin.Failure.Broken(_) =>
          fail("the metadata diagnostic was lost")
    }
    Vector(Status(401), Status(403), Status(429), Status(503)).foreach { status =>
      val outbound = Outbound.scripted(_ => Right(Response(status, Vector.empty, Content.utf8("refused"))))
      assertEquals(
        GrantedHttp(grants, keyring, outbound, diagnostics = GrantedHttp.Diagnostics.Missing).get(url, Vector.empty),
        GrantedHttp(grants, keyring, outbound).get(url, Vector.empty)
      )
    }

  private def answering(status: Status, headers: Header*): (GrantedHttp, AtomicReference[Vector[Request]]) =
    val sent = AtomicReference(Vector.empty[Request])
    val outbound = Outbound.scripted { request =>
      val _ = sent.updateAndGet(_ :+ request)
      Right(Response(status, headers.toVector, Content.utf8("zq body")))
    }
    (GrantedHttp(grants, keyring, outbound), sent)

  test("a host outside the grants is refused as Ungranted and nothing is sent"):
    val (http, sent) = answering(Status(200))
    assertEquals(
      http.get(Http.Url("https://evil.example/steal"), Vector.empty),
      Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted))
    )
    assertEquals(http.get(Http.Url("not a url"), Vector.empty).isLeft, true)
    assertEquals(sent.get(), Vector.empty)

  test("a granted request goes out with its plain headers; the answer's header names are lowered"):
    val (http, sent) = answering(Status(200), Header(Header.Name("Content-Type"), Header.Value("text/plain")))
    val answer = http.get(
      Http.Url("https://eu.mirror.zq.example/works/1"),
      Vector(Http.Header(Http.Header.Name("Accept"), Http.Header.Value.Plain(Http.Header.Value.Text("text/plain"))))
    )
    assertEquals(answer.map(_.status), Right(Http.Answer.Status(200)))
    assertEquals(
      answer.map(_.headers),
      Right(Map(Http.Header.Name("content-type") -> Http.Header.Value.Text("text/plain")))
    )
    assertEquals(sent.get().map(_.url), Vector(Url("https://eu.mirror.zq.example/works/1")))
    assertEquals(sent.get().flatMap(_.headers), Vector(Header(Header.Name("Accept"), Header.Value("text/plain"))))

  test("a query credential leaves as a hidden parameter: never in the URL, filled in from the plugin's secret"):
    val (http, sent) = answering(Status(200))
    val key = Http.Parameter(Http.Parameter.Name("api_key"), Credential(Credential.Setting("api-key")))
    assertEquals(
      http.get(Http.Url("https://api.zq.example/search?q=x"), Vector.empty, Vector(key)).map(_.status),
      Right(Http.Answer.Status(200))
    )
    assertEquals(sent.get().map(_.url), Vector(Url("https://api.zq.example/search?q=x")))
    val carried = sent.get().flatMap(_.parameters)
    assertEquals(carried.map(_.name), Vector(Request.Parameter.Name("api_key")))
    assert(carried.forall(_.value.verifies(Request.Parameter.Value("zq-key"))(_ == _)))
    assertEquals(carried.map(_.value.toString), Vector("Secret(hidden)"))

  test("a query credential the settings do not hold is Invalid and nothing is sent; none at all is a plain get"):
    val (http, sent) = answering(Status(200))
    val missing = Http.Parameter(Http.Parameter.Name("key"), Credential(Credential.Setting("other-key")))
    assertEquals(
      http.get(Http.Url("https://api.zq.example/"), Vector.empty, Vector(missing)),
      Left(Plugin.Failure.Invalid(Plugin.Failure.Field("other-key")))
    )
    assertEquals(sent.get(), Vector.empty)
    assert(http.get(Http.Url("https://api.zq.example/"), Vector.empty, Vector.empty).isRight)
    assertEquals(sent.get().flatMap(_.parameters), Vector.empty)

  test("a query credential follows a redirect on the same host and is dropped on a hop to another host"):
    val (http, sent) = routed(
      Map(
        Url("https://api.zq.example/a") -> moved(Status(302), Header.Value("https://api.zq.example/b")),
        Url("https://api.zq.example/b") -> moved(Status(302), Header.Value("https://eu.mirror.zq.example/c")),
        Url("https://eu.mirror.zq.example/c") -> ok
      )
    )
    val key = Http.Parameter(Http.Parameter.Name("key"), Credential(Credential.Setting("api-key")))
    assert(http.get(Http.Url("https://api.zq.example/a"), Vector.empty, Vector(key)).isRight)
    assertEquals(sent.get().map(_.parameters.size), Vector(1, 1, 0))

  test("the endpoints grant reaches the host a URL setting names, read at the time of each call"):
    val endpoints = Grants(
      Vector(Url.Host("api.zq.example")),
      Vector.empty,
      Vector.empty,
      Vector.empty,
      endpoints = Vector(Settings.Key("mirror-url"))
    )
    val current = AtomicReference(Map("mirror-url" -> "https://books.zq-mirror.example/oai"))
    val settings = new Settings:
      def text(key: Settings.Key) = Right(current.get().get(key.plain).map(Settings.Text.of))
      def texts(key: Settings.Key) = Right(Vector.empty)
      def number(key: Settings.Key) = Right(None)
      def flag(key: Settings.Key) = Right(None)
      def credential(key: Settings.Key) = Right(None)
      def entries(key: Settings.Key) = Right(Vector.empty)
    val sent = AtomicReference(Vector.empty[Request])
    val outbound = Outbound.scripted { request =>
      val _ = sent.updateAndGet(_ :+ request)
      Right(ok)
    }
    val http = GrantedHttp(endpoints, keyring, outbound, settings = Some(settings))
    assert(http.get(Http.Url("https://books.zq-mirror.example/oai?verb=x"), Vector.empty).isRight)
    assertEquals(
      http.get(Http.Url("https://other.zq-mirror.example/oai"), Vector.empty),
      Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted))
    )
    current.set(Map("mirror-url" -> "https://other.zq-mirror.example/"))
    assert(http.get(Http.Url("https://other.zq-mirror.example/oai"), Vector.empty).isRight)
    assertEquals(
      http.get(Http.Url("https://books.zq-mirror.example/oai"), Vector.empty),
      Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted))
    )
    assert(http.get(Http.Url("https://api.zq.example/"), Vector.empty).isRight)
    assertEquals(
      GrantedHttp(endpoints, keyring, outbound).get(Http.Url("https://other.zq-mirror.example/oai"), Vector.empty),
      Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted))
    )
    assertEquals(
      sent.get().map(_.url),
      Vector(
        Url("https://books.zq-mirror.example/oai?verb=x"),
        Url("https://other.zq-mirror.example/oai"),
        Url("https://api.zq.example/")
      )
    )

  test("a credential header leaves as a hidden header carrying the plugin's resolved secret"):
    val (http, sent) = answering(Status(200))
    val hidden = Http.Header(
      Http.Header.Name("Authorization"),
      Http.Header.Value.Hidden(Credential(Credential.Setting("api-key")))
    )
    assertEquals(
      http.get(Http.Url("https://api.zq.example/"), Vector(hidden)).map(_.status),
      Right(Http.Answer.Status(200))
    )
    val carried = sent.get().flatMap(_.hidden)
    assertEquals(carried.map(_.name), Vector(Header.Name("Authorization")))
    assert(carried.forall(_.value.verifies(Header.Value("zq-key"))(_ == _)))
    assertEquals(sent.get().flatMap(_.headers), Vector.empty)

  test("a credential the plugin's settings do not hold is Invalid, naming it, and nothing is sent"):
    val (http, sent) = answering(Status(200))
    val hidden = Http.Header(
      Http.Header.Name("Authorization"),
      Http.Header.Value.Hidden(Credential(Credential.Setting("other-key")))
    )
    assertEquals(
      http.get(Http.Url("https://api.zq.example/"), Vector(hidden)),
      Left(Plugin.Failure.Invalid(Plugin.Failure.Field("other-key")))
    )
    assertEquals(sent.get(), Vector.empty)

  test("a bearer credential stays hidden while the host adds the scheme"):
    val (http, sent) = answering(Status(200))
    val bearer = Http.Header(
      Http.Header.Name("Authorization"),
      Http.Header.Value.Bearer(Credential(Credential.Setting("api-key")))
    )
    assert(http.get(Http.Url("https://api.zq.example/"), Vector(bearer)).isRight)
    val carried = sent.get().flatMap(_.hidden)
    assertEquals(carried.map(_.name), Vector(Header.Name("Authorization")))
    assert(carried.forall(_.value.verifies(Header.Value("Bearer zq-key"))(_ == _)))
    assertEquals(sent.get().flatMap(_.headers), Vector.empty)
    assertEquals(carried.map(_.value.toString), Vector("Secret(hidden)"))

  test("a bearer credential is withheld on a cross-host redirect and rejected when not resolved"):
    val bearer = Http.Header(
      Http.Header.Name("Authorization"),
      Http.Header.Value.Bearer(Credential(Credential.Setting("api-key")))
    )
    val (http, sent) = routed(
      Map(
        Url("https://api.zq.example/a") -> moved(Status(302), Header.Value("https://eu.mirror.zq.example/b")),
        Url("https://eu.mirror.zq.example/b") -> ok
      )
    )
    assert(http.get(Http.Url("https://api.zq.example/a"), Vector(bearer)).isRight)
    assertEquals(sent.get().map(_.hidden.size), Vector(1, 0))
    val (unresolved, none) = answering(Status(200))
    assert(
      unresolved
        .get(
          Http.Url("https://api.zq.example/"),
          Vector(
            Http.Header(
              Http.Header.Name("Authorization"),
              Http.Header.Value.Bearer(Credential(Credential.Setting("missing")))
            )
          )
        )
        .isLeft
    )
    assertEquals(none.get(), Vector.empty)

  test("an answer that is no success is the failure the SPI names for it"):
    def failed(status: Status, headers: Header*): Either[Plugin.Failure, Http.Answer] =
      answering(status, headers*)._1.get(Http.Url("https://api.zq.example/"), Vector.empty)
    assertEquals(failed(Status(404)), Left(Plugin.Failure.NotFound))
    assertEquals(failed(Status(410)), Left(Plugin.Failure.NotFound))
    assertEquals(
      failed(Status(429), Header(Header.Name("Retry-After"), Header.Value("30"))),
      Left(
        Plugin.Failure.RateLimited(
          Some(Plugin.Failure.Seconds(30L)),
          Map(Http.Header.Name("retry-after") -> Http.Header.Value.Text("30"))
        )
      )
    )
    assertEquals(failed(Status(503)), Left(Plugin.Failure.RateLimited(None)))
    assertEquals(failed(Status(403)), Left(Plugin.Failure.Refused(Plugin.Failure.Denial.Forbidden.reason)))
    assertEquals(failed(Status(401)), Left(Plugin.Failure.Refused(Plugin.Failure.Denial.Unauthorized.reason)))
    assertEquals(failed(Status(402)), Left(Plugin.Failure.Refused(Plugin.Failure.Denial.PaymentRequired.reason)))
    assertEquals(
      failed(Status(403), Header(Header.Name("CF-Mitigated"), Header.Value("challenge"))),
      Left(Plugin.Failure.Refused(Plugin.Failure.Denial.Challenged.reason))
    )
    assertEquals(
      failed(Status(503), Header(Header.Name("cf-mitigated"), Header.Value("challenge"))),
      Left(Plugin.Failure.Refused(Plugin.Failure.Denial.Challenged.reason))
    )
    Vector(Status(401), Status(402), Status(403)).foreach(status =>
      assert(failed(status).left.exists(Plugin.Failure.Denial.of(_).isDefined))
    )
    assertEquals(
      failed(Status(401)).left.map(SourceFetcher.Refusal.of),
      Left(SourceFetcher.Refusal.NoEntitlement)
    )
    assertEquals(
      failed(Status(402)).left.map(SourceFetcher.Refusal.of),
      Left(SourceFetcher.Refusal.NoEntitlement)
    )
    assertEquals(failed(Status(403)).left.map(SourceFetcher.Refusal.of), Left(SourceFetcher.Refusal.BotChallenge))
    assertEquals(Plugin.Failure.Denial.of(Plugin.Failure.Refused(Plugin.Failure.Reason("mine"))), None)
    assertEquals(Plugin.Failure.Denial.of(Plugin.Failure.NotFound), None)
    assertEquals(failed(Status(500)), Left(Plugin.Failure.Unreachable))
    assertEquals(failed(Status(302)), Left(Plugin.Failure.Unreachable))

  test("an upstream that cannot be reached is Unreachable"):
    val outbound = Outbound.scripted(request =>
      Left(NonEmptyVector.one(HttpProblem.Unreachable(request.url, Fault(Fault.Failure("zq"), None, Fault.Trace.none))))
    )
    assertEquals(
      GrantedHttp(grants, keyring, outbound).get(Http.Url("https://api.zq.example/"), Vector.empty),
      Left(Plugin.Failure.Unreachable)
    )

  private def routed(answers: Map[Url, Response]): (GrantedHttp, AtomicReference[Vector[Request]]) =
    val sent = AtomicReference(Vector.empty[Request])
    val outbound = Outbound.scripted { request =>
      val _ = sent.updateAndGet(_ :+ request)
      Right(answers.getOrElse(request.url, Response(Status(404), Vector.empty, Content.utf8(""))))
    }
    (GrantedHttp(grants, keyring, outbound), sent)

  private def moved(status: Status, location: Header.Value): Response =
    Response(status, Vector(Header(Header.Name("Location"), location)), Content.utf8(""))

  test("a redirect inside the grants is followed, a relative one too, each hop judged by the grants again"):
    val (http, sent) = routed(
      Map(
        Url("https://api.zq.example/a") -> moved(Status(302), Header.Value("https://eu.mirror.zq.example/b")),
        Url("https://eu.mirror.zq.example/b") -> moved(Status(301), Header.Value("/c?x=1")),
        Url("https://eu.mirror.zq.example/c?x=1") -> ok
      )
    )
    assertEquals(
      http.get(Http.Url("https://api.zq.example/a"), Vector.empty).map(_.status),
      Right(Http.Answer.Status(200))
    )
    assertEquals(
      sent.get().map(_.url),
      Vector(
        Url("https://api.zq.example/a"),
        Url("https://eu.mirror.zq.example/b"),
        Url("https://eu.mirror.zq.example/c?x=1")
      )
    )

  test("a redirect to a host outside the grants is refused as Ungranted and never sent"):
    val (http, sent) =
      routed(Map(Url("https://api.zq.example/a") -> moved(Status(307), Header.Value("https://evil.example/steal"))))
    assertEquals(
      http.get(Http.Url("https://api.zq.example/a"), Vector.empty),
      Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted))
    )
    assertEquals(sent.get().map(_.url), Vector(Url("https://api.zq.example/a")))

  test("a redirect to another scheme than http or https is not followed"):
    val (http, sent) =
      routed(Map(Url("https://api.zq.example/a") -> moved(Status(302), Header.Value("file:///etc/passwd"))))
    assertEquals(http.get(Http.Url("https://api.zq.example/a"), Vector.empty), Left(Plugin.Failure.Unreachable))
    assertEquals(sent.get().size, 1)

  test("a credential follows a redirect on the same host and is dropped on a hop to another granted host"):
    val (http, sent) = routed(
      Map(
        Url("https://api.zq.example/a") -> moved(Status(302), Header.Value("https://api.zq.example/b")),
        Url("https://api.zq.example/b") -> moved(Status(302), Header.Value("https://eu.mirror.zq.example/c")),
        Url("https://eu.mirror.zq.example/c") -> ok
      )
    )
    assertEquals(
      http.get(Http.Url("https://api.zq.example/a"), Vector(credential)).map(_.status),
      Right(Http.Answer.Status(200))
    )
    assertEquals(sent.get().map(_.hidden.size), Vector(1, 1, 0))

  test("a credential is dropped on a hop to the same host over another scheme or port"):
    val (http, sent) = routed(
      Map(
        Url("https://api.zq.example/a") -> moved(Status(302), Header.Value("http://api.zq.example/b")),
        Url("http://api.zq.example/b") -> moved(Status(302), Header.Value("https://api.zq.example:8443/c")),
        Url("https://api.zq.example:8443/c") -> ok
      )
    )
    assertEquals(
      http.get(Http.Url("https://api.zq.example/a"), Vector(credential)).map(_.status),
      Right(Http.Answer.Status(200))
    )
    assertEquals(sent.get().map(_.hidden.size), Vector(1, 0, 0))

  test("more than five redirects in a row are Unreachable"):
    val (http, sent) = routed(
      Map(
        Url("https://api.zq.example/0") -> moved(Status(302), Header.Value("/1")),
        Url("https://api.zq.example/1") -> moved(Status(302), Header.Value("/2")),
        Url("https://api.zq.example/2") -> moved(Status(302), Header.Value("/3")),
        Url("https://api.zq.example/3") -> moved(Status(302), Header.Value("/4")),
        Url("https://api.zq.example/4") -> moved(Status(302), Header.Value("/5")),
        Url("https://api.zq.example/5") -> moved(Status(302), Header.Value("/6")),
        Url("https://api.zq.example/6") -> ok
      )
    )
    assertEquals(http.get(Http.Url("https://api.zq.example/0"), Vector.empty), Left(Plugin.Failure.Unreachable))
    assertEquals(sent.get().size, 6)

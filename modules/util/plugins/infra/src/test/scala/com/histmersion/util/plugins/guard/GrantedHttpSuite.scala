package com.histmersion.util.plugins.guard

import com.histmersion.domain.kernel.problem.Fault
import com.histmersion.plugin.api.{Credential, Http, Plugin}
import com.histmersion.util.http.{Header, Http as Outbound, HttpProblem, Request, Response, Status, Url}
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.plugins.Grants
import com.histmersion.util.storage.Content
import java.util.concurrent.atomic.AtomicReference
import munit.FunSuite

final class GrantedHttpSuite extends FunSuite:
  private val grants = Grants(Vector(Url.Host("api.zq.example"), Url.Host("*.mirror.zq.example")))

  private def answering(status: Status, headers: Header*): (GrantedHttp, AtomicReference[Vector[Request]]) =
    val sent = AtomicReference(Vector.empty[Request])
    val outbound = Outbound.scripted { request =>
      val _ = sent.updateAndGet(_ :+ request)
      Right(Response(status, headers.toVector, Content.utf8("zq body")))
    }
    (GrantedHttp(grants, outbound), sent)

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

  test("a credential header is not sent until the host can sign requests"):
    val (http, sent) = answering(Status(200))
    val hidden = Http.Header(
      Http.Header.Name("Authorization"),
      Http.Header.Value.Hidden(Credential(Credential.Setting("api-key")))
    )
    assertEquals(
      http.get(Http.Url("https://api.zq.example/"), Vector(hidden)),
      Left(Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted))
    )
    assertEquals(sent.get(), Vector.empty)

  test("an answer that is no success is the failure the SPI names for it"):
    def failed(status: Status, headers: Header*): Either[Plugin.Failure, Http.Answer] =
      answering(status, headers*)._1.get(Http.Url("https://api.zq.example/"), Vector.empty)
    assertEquals(failed(Status(404)), Left(Plugin.Failure.NotFound))
    assertEquals(failed(Status(410)), Left(Plugin.Failure.NotFound))
    assertEquals(
      failed(Status(429), Header(Header.Name("Retry-After"), Header.Value("30"))),
      Left(Plugin.Failure.RateLimited(Some(Plugin.Failure.Seconds(30L))))
    )
    assertEquals(failed(Status(503)), Left(Plugin.Failure.RateLimited(None)))
    assertEquals(
      failed(Status(403)),
      Left(Plugin.Failure.Refused(Plugin.Failure.Reason("the upstream refused the request")))
    )
    assertEquals(failed(Status(500)), Left(Plugin.Failure.Unreachable))
    assertEquals(failed(Status(302)), Left(Plugin.Failure.Unreachable))

  test("an upstream that cannot be reached is Unreachable"):
    val outbound = Outbound.scripted(request =>
      Left(NonEmptyVector.one(HttpProblem.Unreachable(request.url, Fault(Fault.Failure("zq"), None))))
    )
    assertEquals(
      GrantedHttp(grants, outbound).get(Http.Url("https://api.zq.example/"), Vector.empty),
      Left(Plugin.Failure.Unreachable)
    )

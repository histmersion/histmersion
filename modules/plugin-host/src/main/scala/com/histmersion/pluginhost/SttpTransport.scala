package com.histmersion
package pluginhost

import com.histmersion.util.problem.{External, Problem}
import com.histmersion.plugin.Plugin
import com.histmersion.api.log.LogEvent
import com.histmersion.util.log.TraceScope
import sttp.client4.*
import sttp.client4.httpclient.HttpClientSyncBackend
import sttp.model.Uri

import java.util.Locale
import scala.concurrent.duration.*
import com.histmersion.domain.CoreQuota
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{atBoundary, BoundaryKind}
import com.histmersion.lint.{tolerated, LintRule}

@atBoundary(BoundaryKind.Http, "sends HTTP requests with sttp")
final class SttpTransport(timeoutSeconds: SttpTransport.TimeoutSeconds, tls: Option[javax.net.ssl.SSLContext] = None)
    extends HttpTransport:
  private val backend = tls.fold(HttpClientSyncBackend(customizeRequest = SttpTransport.http11)) { ctx =>
    HttpClientSyncBackend.usingClient(
      java.net.http.HttpClient
        .newBuilder()
        .followRedirects(java.net.http.HttpClient.Redirect.NEVER)
        .connectTimeout(java.time.Duration.ofMillis(BackendOptions.Default.connectionTimeout.toMillis))
        .sslContext(ctx)
        .build(),
      customizeRequest = SttpTransport.http11
    )
  }

  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def get(
      url: HttpTransport.Url,
      headers: Map[CoreQuota.HeaderName, CoreQuota.HeaderValue]
  ): Either[Problem, HttpAnswer] =
    Uri.parse(url.value).left.map(SttpTransport.malformed(url, _)).flatMap { uri =>
      val req = basicRequest
        .get(uri)
        .headers(headers.map((k, v) => k.value -> v.value))
        .readTimeout(timeoutSeconds.value.seconds)
        .response(asByteArrayAlways)
      val started = System.nanoTime()
      val sent = scala.util.Try(req.send(backend))
      TraceScope.record(
        LogEvent.What.ProviderCalled(
          LogEvent.Upstream.of(url.upstream),
          LogEvent.Host.of(url.upstream),
          sent.toOption.map(r => LogEvent.Status.of(r.code)),
          LogEvent.Millis.between(started, System.nanoTime())
        )
      )
      sent.toEither.left
        .map(e => Problem.Upstream.Unreachable.here(url.upstream, url.address, External.Reported.of(e)))
        .map(resp =>
          HttpAnswer(
            HttpAnswer.Code(resp.code.code),
            resp.headers.reverse
              .map(h => CoreQuota.HeaderName(h.name.toLowerCase(Locale.ROOT)) -> CoreQuota.HeaderValue(h.value))
              .toMap,
            HttpAnswer.Body(resp.body)
          )
        )
    }

object SttpTransport:
  type TimeoutSeconds = TimeoutSeconds.T
  object TimeoutSeconds extends Newtype[Int, Pure]

  def malformed(url: HttpTransport.Url, why: String): Problem =
    Problem.Invalid.Malformed.here(
      Problem.TypeName("URL"),
      Problem.Constraint(Problem.Constraint.Name("http-url"), Problem.Constraint.Description(s"$why")),
      Problem.Raw(s"$url")
    )

  val http11: java.net.http.HttpRequest => java.net.http.HttpRequest = r =>
    java.net.http.HttpRequest.newBuilder(r, (_, _) => true).version(java.net.http.HttpClient.Version.HTTP_1_1).build()

package com.histmersion
package upstreams.core
import com.histmersion.util.json.RawJson
import com.histmersion.util.json.RawJson.*
import com.histmersion.util.json.JsonCodec.given
import hearth.kindlings.jsoniterjson.Json
import com.histmersion.util.problem.{External, Problem}

import com.histmersion.plugin.Header
import com.histmersion.plugin.UpstreamQuota

import java.nio.charset.StandardCharsets.UTF_8
import com.histmersion.domain.library.acquisition.CoreEndpoint
import com.histmersion.upstreams.http.Url
import com.histmersion.upstreams.landing.RepositoryLanding.Candidate
import com.histmersion.plugin.Plugin
import com.histmersion.upstreams.PageSize
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{atBoundary, BoundaryKind}
import com.histmersion.lint.{tolerated, LintRule}

@atBoundary(BoundaryKind.Http, "calls CORE's works search and its output download, and returns their answers")
final class CoreApi(core: CoreEndpoint, http: Plugin.Http, quota: UpstreamQuota):

  def downloadOutput(
      key: CoreApi.SearchWorksKey,
      output: CoreApi.OutputId,
      purpose: UpstreamQuota.TakePurpose
  ): Either[CoreFailure, Plugin.HttpResponse.Body] =
    quota.take(purpose) match
      case Left(why) => Left(CoreFailure.Skipped(why))
      case Right(_)  =>
        val url = output.downloadUrl(core.url)
        http.fetch(url, Map(key.bearer)) match
          case Left(why)    => Left(CoreFailure.Failed(why))
          case Right(reply) =>
            quota.observe(reply.status, reply.headers)
            val answered = Problem.Upstream.Http.here(
              Problem.Upstream.Name("core"),
              Problem.Upstream.Url.of(url),
              reply.status,
              External.ReplyExcerpt("no PDF")
            )
            if reply.status.asksToWait then Left(CoreFailure.Skipped(answered))
            else if reply.status.isSuccess then Right(reply.body)
            else Left(CoreFailure.Failed(answered))

  @tolerated(LintRule.G45Boundary, "pending G45 (boundaries lift type classes instead of hand .value)")
  def searchWorks(
      key: CoreApi.SearchWorksKey,
      query: CoreApi.SearchWorksQuery,
      limit: PageSize,
      purpose: UpstreamQuota.TakePurpose
  ): Either[CoreFailure, Json] =
    val url =
      Url(Candidate.Url(core.url.value), Url.UrlPath("/search/works/"), "q" -> (query).value, "limit" -> limit.toString)
    quota.take(purpose) match
      case Left(why) => Left(CoreFailure.Skipped(why))
      case Right(_)  =>
        http.fetch(
          Plugin.Http.Url(url.value),
          Map {
            val refactorTuple = "Authorization" -> s"Bearer $key";
            (Header.Name(refactorTuple._1), Header.Value(refactorTuple._2))
          }
        ) match
          case Left(e)  => Left(CoreFailure.Failed(e))
          case Right(a) =>
            quota.observe(a.status, a.headers)
            val answered = Problem.Upstream.Http.here(
              Problem.Upstream.Name("core"),
              Problem.Upstream.Url(s"$url"),
              a.status,
              External.ReplyExcerpt.head(String(a.body.value, UTF_8))
            )
            if a.status == Problem.Upstream.Status(429) then Left(CoreFailure.Skipped(answered))
            else if (a.status).value >= 400 then Left(CoreFailure.Failed(answered))
            else
              RawJson
                .parse(String(a.body.value, UTF_8))
                .left
                .map(e =>
                  CoreFailure.Failed(
                    Problem.Upstream.BadReply.here(
                      Problem.Upstream.Name("core"),
                      Problem.Upstream.Url(s"$url"),
                      Problem.Upstream.Shape.Json,
                      External.Reported.of(s"$e")
                    )
                  )
                )

object CoreApi:
  type SearchWorksKey = SearchWorksKey.T
  object SearchWorksKey extends Newtype[String, Pure]:
    extension (key: SearchWorksKey)
      def bearer: (Header.Name, Header.Value) = Header.Name("Authorization") -> Header.Value(s"Bearer ${key.value}")

  type OutputId = OutputId.T
  object OutputId extends Newtype[String, Pure]:
    extension (id: OutputId)
      def downloadUrl(api: CoreEndpoint.Url): Plugin.Http.Url = Plugin.Http.Url(s"$api/outputs/${id.value}/download")
  type SearchWorksQuery = SearchWorksQuery.T
  object SearchWorksQuery extends Newtype[String, Pure]

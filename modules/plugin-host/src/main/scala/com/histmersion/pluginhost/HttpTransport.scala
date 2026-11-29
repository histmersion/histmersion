package com.histmersion
package pluginhost

import com.histmersion.plugin.Plugin
import com.histmersion.util.problem.{External, Problem}
import scala.jdk.CollectionConverters.*
import com.histmersion.domain.CoreQuota
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

trait HttpTransport:
  def get(
      url: HttpTransport.Url,
      headers: Map[CoreQuota.HeaderName, CoreQuota.HeaderValue]
  ): Either[Problem, HttpAnswer]

object HttpTransport:
  type TimeoutSeconds = TimeoutSeconds.T
  object TimeoutSeconds extends Newtype[Int, Pure]
  type Url = Url.T
  object Url extends Newtype[String, Pure]:
    extension (url: Url)
      def upstream: Problem.Upstream.Name =
        Problem.Upstream.Name(
          s"${scala.util.Try(java.net.URI.create(s"$url").getHost).toOption.flatMap(Option(_)).getOrElse(s"$url")}"
        )

      @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
      def address: Problem.Upstream.Url = Problem.Upstream.Url(s"$url")

      def answered(status: Problem.Upstream.Status, body: Array[Byte]): Problem =
        Problem.Upstream.Http.here(
          url.upstream,
          url.address,
          status,
          External.ReplyExcerpt.head(new String(body, "UTF-8"))
        )

package com.histmersion
package web

import com.histmersion.api.Api
import com.histmersion.util.problem.{External, Problem}
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
final case class ServerUnreachable(reported: External.Reported) extends Exception(s"$reported")

object ServerUnreachable:

  def of(thrown: Throwable): ServerUnreachable = ServerUnreachable(External.Reported.of(thrown))

  def unexpected(thrown: Throwable): Api.Error =
    Api.Error(
      Problem.Internal.Unexpected(
        Problem.Internal.Id(f"page-${scala.util.Random.nextInt(0x1000000)}%06x"),
        Problem.Where("the page"),
        Problem.Internal.ExceptionName.of(thrown),
        External.Reported.of(thrown)
      )
    )

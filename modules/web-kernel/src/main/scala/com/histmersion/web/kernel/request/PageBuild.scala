package com.histmersion.web.kernel.request

import com.histmersion.api.kernel.BuildId
import com.raquo.laminar.api.L.{Signal, Var}

final class PageBuild(page: Option[BuildId]):
  private val verdict: Var[BuildId.Verdict] = Var(BuildId.Verdict.Unknown)

  val updated: Signal[Boolean] = verdict.signal.map(_ == BuildId.Verdict.Updated)

  def answered(server: Option[BuildId]): Unit =
    if verdict.now() != BuildId.Verdict.Updated then verdict.set(BuildId.verdict(page = page, server = server))

object PageBuild:
  def of(scriptSource: Option[String]): PageBuild =
    PageBuild(
      scriptSource
        .flatMap(source => source.split("[?&]v=", 2).lift(1))
        .map(_.takeWhile(_ != '&'))
        .flatMap(BuildId.read)
    )

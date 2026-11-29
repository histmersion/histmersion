package com.histmersion
package domain.library.acquisition
import hearth.kindlings.jsoniterjson.Json
import com.histmersion.util.problem.Problem

import com.histmersion.domain.HttpPolicy

import com.histmersion.domain.CoreQuota
import com.histmersion.pluginhost.{HttpAnswer, HttpTransport, PolicyHttp}
import com.histmersion.upstreams.landing.RepositoryLanding

trait Http:
  def json(
      url: Http.Url,
      headers: Map[CoreQuota.HeaderName, CoreQuota.HeaderValue] = Map.empty
  ): Either[Problem, Json]
  def text(
      url: Http.Url,
      headers: Map[CoreQuota.HeaderName, CoreQuota.HeaderValue] = Map.empty
  ): Either[Problem, Http.Text]
  def bytes(
      url: Http.Url,
      headers: Map[CoreQuota.HeaderName, CoreQuota.HeaderValue] = Map.empty
  ): Either[Problem, HttpAnswer.Body]

  def once(
      url: Http.Url,
      headers: Map[CoreQuota.HeaderName, CoreQuota.HeaderValue] = Map.empty
  ): Either[Problem, HttpAnswer] =
    bytes(url, headers).map(HttpAnswer(HttpAnswer.Code(200), Map.empty, _))

object Http:

  export RepositoryLanding.Candidate.Url
  export HttpAnswer.Text

  val UserAgent = PolicyHttp.UserAgent

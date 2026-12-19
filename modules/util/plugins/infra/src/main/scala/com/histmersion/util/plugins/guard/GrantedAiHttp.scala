package com.histmersion
package util.plugins.guard

import domain.kernel.problem.Problems
import plugin.api.{AiFailure, AiHttp, Http, Settings}
import util.http.{Client, Http as Outbound, HttpProblem, Method, Request, Response, Url}
import util.plugins.{Grants, Keyring}
import util.storage.Content

final class GrantedAiHttp(grants: Grants, settings: Settings, keyring: Keyring, outbound: Outbound) extends AiHttp:
  def post(
      url: Http.Url,
      headers: Vector[Http.Header],
      body: AiHttp.Body,
      timeout: AiHttp.TimeoutSeconds
  ): Either[AiFailure, AiHttp.Answer] =
    val target = Url.lift.rewrapped(url)
    val seconds = Client.Seconds.lift.parsed(timeout).getOrElse(Client.Seconds(1L))
    for
      _ <- Either.cond(target.transport.isDefined && target.host.isDefined, (), GrantedAiHttp.notHttp(url))
      _ <- Either.cond(reaches(target), (), AiFailure.Ungranted(url))
      hidden <- GrantedHttp
        .signed(headers, keyring)
        .left
        .map(_ => AiFailure.Unset(Settings.Key("api-key")))
      request = Request(
        Method.Post,
        target,
        GrantedHttp.plain(headers),
        hidden,
        Some(Content.utf8(body.plain)),
        Some(seconds),
        Client.Protocol.Http1
      )
      answer <- outbound.send(request).left.map(problems => GrantedAiHttp.unanswered(url, timeout, problems))
    yield GrantedAiHttp.answered(answer)

  private def reaches(target: Url): Boolean =
    grants.reaches(target) == Url.Coverage.Within || target.host.exists(host => endpoints.contains(host))

  private def endpoints: Vector[Url.Host] =
    grants.endpoints.flatMap(key =>
      settings.text(key).toOption.flatten.flatMap(text => Url.lift.rewrapped(text).host).toVector
    )

object GrantedAiHttp:
  private def notHttp(url: Http.Url): AiFailure =
    AiFailure.Unreachable(url, AiFailure.Reason("not an http or https URL with a host"))

  private def unanswered(url: Http.Url, timeout: AiHttp.TimeoutSeconds, problems: Problems): AiFailure =
    val reason = problems.head match
      case HttpProblem.TimedOut(_, _)    => AiFailure.Reason.of(s"no answer within ${timeout.plain} s")
      case HttpProblem.Unresolved(_, _)  => AiFailure.Reason("the host's name does not resolve")
      case HttpProblem.Malformed(_)      => AiFailure.Reason("not an http or https URL with a host")
      case HttpProblem.Unreachable(_, _) => AiFailure.Reason("no connection")
      case _                             => AiFailure.Reason("no answer")
    AiFailure.Unreachable(url, reason)

  private def answered(response: Response): AiHttp.Answer =
    AiHttp.Answer(
      AiHttp.Answer.Status.lift.rewrapped(response.status),
      response.headers
        .map(header =>
          Http.Header.Name.lift.rewrapped(header.name.lowered) -> Http.Header.Value.Text.lift.rewrapped(header.value)
        )
        .distinctBy(_._1)
        .toMap,
      AiHttp.Body.of(response.body.text)
    )

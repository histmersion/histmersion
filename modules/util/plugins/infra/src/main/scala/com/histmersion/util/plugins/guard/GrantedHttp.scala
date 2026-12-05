package com.histmersion.util.plugins.guard

import com.histmersion.plugin.api.{Http, Plugin}
import com.histmersion.util.http.{Header, Http as Outbound, Method, Request, Response, Status, Url}
import com.histmersion.util.plugins.Grants

final class GrantedHttp(grants: Grants, outbound: Outbound) extends Http:
  def get(url: Http.Url, headers: Vector[Http.Header]): Either[Plugin.Failure, Http.Answer] =
    val target = Url.lift.rewrapped(url)
    grants.reaches(target) match
      case Url.Coverage.Outside => Left(GrantedHttp.ungranted)
      case Url.Coverage.Within  =>
        for
          sent <- GrantedHttp.wire(headers)
          answer <- outbound.send(Request(Method.Get, target, sent, None)).left.map(_ => Plugin.Failure.Unreachable)
          judged <- GrantedHttp.judged(answer)
        yield judged

object GrantedHttp:
  private def ungranted: Plugin.Failure = Plugin.Failure.Broken(Plugin.Failure.Breakage.Ungranted)

  private def wire(headers: Vector[Http.Header]): Either[Plugin.Failure, Vector[Header]] =
    headers.foldLeft[Either[Plugin.Failure, Vector[Header]]](Right(Vector.empty)) { (sent, header) =>
      header.value match
        case Http.Header.Value.Plain(text) =>
          sent.map(_ :+ Header(Header.Name.lift.rewrapped(header.name), Header.Value.lift.rewrapped(text)))
        case Http.Header.Value.Hidden(_) => Left(ungranted)
    }

  private def judged(answer: Response): Either[Plugin.Failure, Http.Answer] =
    answer.status.family match
      case Status.Family.Success =>
        Right(
          Http.Answer(
            Http.Answer.Status.lift.rewrapped(answer.status),
            answer.headers
              .map(header =>
                Http.Header.Name.lift.rewrapped(header.name.lowered) -> Http.Header.Value.Text.lift
                  .rewrapped(header.value)
              )
              .distinctBy(_._1)
              .toMap,
            Http.Answer.Body.of(answer.body.toBytes)
          )
        )
      case Status.Family.Informational | Status.Family.Redirection | Status.Family.ClientError |
          Status.Family.ServerError =>
        Left(failure(answer))

  private def failure(answer: Response): Plugin.Failure =
    if answer.status == Status(404) || answer.status == Status(410) then Plugin.Failure.NotFound
    else if answer.status == Status(429) || answer.status == Status(503) then
      Plugin.Failure.RateLimited(answer.retryAfter.map(Plugin.Failure.Seconds.lift.rewrapped(_)))
    else if answer.status == Status(401) || answer.status == Status(402) || answer.status == Status(403) then
      Plugin.Failure.Refused(Plugin.Failure.Reason("the upstream refused the request"))
    else Plugin.Failure.Unreachable

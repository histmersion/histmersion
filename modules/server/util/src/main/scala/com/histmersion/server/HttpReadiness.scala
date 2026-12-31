package com.histmersion
package server

import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import kernel.boundary.json.NewtypeJson.given
import util.http.{Http, Request, Status, Url}
import util.nonempty.NonEmptyVector

import sttp.model.Uri
import sttp.tapir.{Codec, CodecFormat, DecodeResult}

object HttpReadiness:
  def path: Vector[String] = Vector("api", "health")

  enum Problem extends KernelProblem derives CanEqual:
    case MalformedAddress
    case Unexpected(status: Status)
    def outcome: Outcome = Outcome.Unavailable

  def checked(host: String, port: Int)(using http: Http^): Either[Problems, Unit] =
    val local = host match
      case "0.0.0.0"     => "127.0.0.1"
      case "::" | "[::]" => "::1"
      case other         => other.stripPrefix("[").stripSuffix("]")
    val target = summon[Codec[String, Url, CodecFormat.TextPlain]].decode(Uri(local, port, path).toString) match
      case DecodeResult.Value(url) => Right(url)
      case _                       => Left(NonEmptyVector.one(Problem.MalformedAddress))
    target
      .flatMap(url => http.send(Request.get(url)))
      .flatMap(response =>
        Either.cond(
          response.status == Status(200) || response.status == Status(401) || response.status == Status(403),
          (),
          NonEmptyVector.one(Problem.Unexpected(response.status))
        )
      )

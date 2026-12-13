package com.histmersion
package server

import api.kernel.operation.Operation
import api.kernel.problem.{Error, Outcome, Problem}
import kernel.Newtype
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure
import sttp.model.StatusCode
import sttp.shared.Identity
import sttp.tapir.{endpoint, paths, statusCode, stringToPath}
import sttp.tapir.server.ServerEndpoint

object ApiFallback:
  def route: ServerEndpoint[Any, Identity] =
    endpoint
      .in("api")
      .in(paths)
      .out(statusCode(StatusCode.NotFound))
      .out(Operation.json[Error])
      .serverLogicSuccess[Identity](segments =>
        Error(
          Outcome.NotFound,
          NonEmptyVector.one(
            Problem(
              Problem.Group("http"),
              Problem.Case("MissingEndpoint"),
              Problem.Text.lift.carried(Line.missing(segments))
            )
          )
        )
      )

  private type Line = Line.T
  private object Line extends Newtype[String, Pure]:
    def missing(segments: List[String]): Line =
      carry(s"no HTTP api endpoint '${segments.mkString("/api/", "/", "")}'")

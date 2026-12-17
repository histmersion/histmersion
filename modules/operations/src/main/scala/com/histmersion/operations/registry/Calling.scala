package com.histmersion
package operations.registry

import api.kernel.creator.Creation
import api.kernel.operation.{Operation, Surface}
import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector

import sttp.tapir.{AttributeKey, DecodeResult}
import sttp.tapir.model.ServerRequest

private[registry] object Calling:
  private val key: AttributeKey[Surface] = AttributeKey[Surface]

  def mcp(request: ServerRequest): ServerRequest = request.attribute(key, Surface.Mcp)
  def surface(request: ServerRequest): Surface = request.attribute(key).getOrElse(Surface.Rest)

  def requested(request: ServerRequest): Either[Problems, Creation.Requested] =
    request.header(Creation.Requested.header) match
      case None       => Right(Creation.Requested.unstated)
      case Some(text) =>
        Operation.json[Creation.Requested].codec.decode(text) match
          case DecodeResult.Value(asked) => Right(asked)
          case _                         => Left(NonEmptyVector.one(RequestedCreator.Problem.Unreadable))

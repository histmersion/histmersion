package com.histmersion
package operations.registry

import api.kernel.operation.{Catalogue, Command, Input, Operation, Output, Surface}
import api.kernel.problem.Error
import domain.kernel.principal.Principal
import domain.kernel.problem.{Problem, Problems}
import operations.grant.Authorizer
import util.nonempty.NonEmptyVector
import util.runtime.{Request, Response}

import sttp.model.StatusCode
import sttp.model.{Header, HeaderNames}
import sttp.shared.Identity
import sttp.tapir.{
  extractFromRequest,
  headers,
  inputStreamBody,
  inputStreamRangeBody,
  statusCode,
  AnyEndpoint,
  InputStreamRange
}
import sttp.tapir.model.ServerRequest
import sttp.tapir.server.ServerEndpoint
import sttp.tapir.server.interceptor.decodefailure.{DecodeFailureHandler, DefaultDecodeFailureHandler}
import sttp.tapir.server.model.ValuedEndpointOutput

import java.io.InputStream

final class Registry(
    authentication: Authentication,
    authorizer: Authorizer,
    answers: Answers
):
  def rest[Op[_, _]](catalogue: Catalogue[Op], handlers: Handlers[Op]^): Vector[ServerEndpoint[Any, Identity]] =
    rest(catalogue, handlers, Response.Transport.unavailable)

  def rest[Op[_, _]](
      catalogue: Catalogue[Op],
      handlers: Handlers[Op]^,
      transport: Response.Transport^
  ): Vector[ServerEndpoint[Any, Identity]] =
    catalogue.operations.collect:
      case Catalogue.Declared(declared) if Registry.offers(catalogue, declared, Surface.Rest) =>
        served(catalogue, handlers, declared, transport)

  def documented[Op[_, _]](catalogue: Catalogue[Op]): Vector[AnyEndpoint] =
    references(catalogue).flatMap(_.endpoint)

  def references[Op[_, _]](catalogue: Catalogue[Op]): Vector[OperationReference] =
    catalogue.operations.map:
      case Catalogue.Declared(declared) =>
        val operation = catalogue.operation(declared)
        OperationReference(
          operation.id,
          catalogue.command(declared),
          operation.surfaces,
          Option.when(operation.surfaces.offered.contains(Surface.Rest))(Registry.documented(operation))
        )

  def commands[Op[_, _]](catalogue: Catalogue[Op]): Vector[Command] =
    catalogue.operations.collect:
      case Catalogue.Declared(declared) if Registry.offers(catalogue, declared, Surface.Cli) =>
        catalogue.command(declared)

  def tools[Op[_, _]](catalogue: Catalogue[Op], rendering: Tool.Rendering[Op]): Vector[Tool] =
    catalogue.operations.collect:
      case Catalogue.Declared(declared) if Registry.offers(catalogue, declared, Surface.Mcp) =>
        Tool.of(catalogue, declared, rendering)

  def mcp(
      tools: Vector[Tool],
      rest: Vector[ServerEndpoint[Any, Identity]],
      about: Mcp.About,
      limits: () => Mcp.Limits
  ): ServerEndpoint[Any, Identity] =
    Mcp(authentication, authorizer, answers, InProcess(rest, decodeFailures), decodeFailures, limits)
      .endpoint(tools, about)

  def gatedMcp(gate: Mcp.Gate, about: Mcp.About, limits: () => Mcp.Limits): ServerEndpoint[Any, Identity] =
    Mcp(authentication, authorizer, answers, InProcess(Vector.empty, decodeFailures), decodeFailures, limits)
      .gated(gate, about)

  def gatedRest[Op[_, _], I, O](
      catalogue: Catalogue[Op],
      declared: Op[I, O],
      gate: Gated[I, O]^
  ): ServerEndpoint[Any, Identity] =
    val asked = Registry.parameters(catalogue.operation(declared).endpoint)
    catalogue
      .operation(declared)
      .endpoint
      .securityIn(extractFromRequest(request => request))
      .handleSecurity(request =>
        authentication
          .reached(request)
          .flatMap(_ => Registry.admitted(asked, request))
          .map(_ => request)
          .left
          .map(answers.error)
      )
      .handle((request: ServerRequest) =>
        (input: I) =>
          Registry
            .attempt(
              gate.answer(
                input,
                request.header(HeaderNames.Authorization).map(Gated.Authorization.of),
                authentication.principal(request)
              )
            )
            .left
            .map(answers.error)
      )

  private def streamed[Op[_, _], I, O](
      catalogue: Catalogue[Op],
      handlers: Handlers[Op]^,
      declared: Op[I, O],
      metadata: O -> Output.Download,
      transport: Response.Transport^
  ): ServerEndpoint[Any, Identity] =
    val asked = Registry.parameters(catalogue.operation(declared).endpoint)
    catalogue
      .operation(declared)
      .endpoint
      .copy(output = headers.and(inputStreamRangeBody))
      .securityIn(extractFromRequest(request => request))
      .handleSecurity(request =>
        authentication
          .principal(request)
          .flatMap(principal => Registry.admitted(asked, request).map(_ => principal))
          .left
          .map(answers.error)
      )
      .handle((principal: Principal) =>
        (input: I) =>
          Registry
            .attempt(handlers.answer(declared, input, principal))
            .flatMap { answer =>
              val download = metadata(answer)
              download.bytes
                .fold[Either[Problems, Option[Response.Size]]](Right(None))(bytes =>
                  Response.Size.lift
                    .parsed(bytes)
                    .left
                    .map(_ => NonEmptyVector.one(Response.Refused.SizeMismatch))
                    .map(Some(_))
                )
                .map { size =>
                  val producer = new Response.Producer:
                    def produce(response: Response^): Either[Problems, Unit] =
                      Registry.attempt(handlers.stream(declared, input, principal, response))
                  (
                    List(
                      Header("Content-Type", download.contentType),
                      Header("Content-Disposition", download.disposition),
                      Header("Transfer-Encoding", "chunked")
                    ),
                    InputStreamRange(() => transport.input(producer, handlers.streamChunkSize, size))
                  )
                }
            }
            .left
            .map(answers.error)
      )

  private def ordinary[Op[_, _], I, O](
      catalogue: Catalogue[Op],
      handlers: Handlers[Op]^,
      declared: Op[I, O]
  ): ServerEndpoint[Any, Identity] =
    val asked = Registry.parameters(catalogue.operation(declared).endpoint)
    catalogue
      .operation(declared)
      .endpoint
      .securityIn(extractFromRequest(request => request))
      .handleSecurity(request =>
        authentication
          .principal(request)
          .flatMap(principal => Registry.admitted(asked, request).map(_ => principal))
          .flatMap(principal =>
            Calling
              .requested(request)
              .map(requested => Caller(principal, Calling.surface(request), requested))
          )
          .left
          .map(answers.error)
      )
      .handle((caller: Caller) =>
        (input: I) => Registry.attempt(handlers.answerFrom(declared, input, caller)).left.map(answers.error)
      )

  private def received[Op[_, _], I, O](
      catalogue: Catalogue[Op],
      handlers: Handlers[Op]^,
      declared: Op[I, O]
  ): ServerEndpoint[Any, Identity] =
    val operation = catalogue.operation(declared)
    val asked = Registry.parameters(operation.endpoint)
    operation.endpoint
      .copy(input = operation.endpoint.input.map(value => Registry.Received(value))(_.value).and(inputStreamBody))
      .securityIn(extractFromRequest(request => request))
      .handleSecurity(request =>
        authentication
          .principal(request)
          .flatMap(principal => Registry.admitted(asked, request).map(_ => principal))
          .flatMap(principal =>
            Calling
              .requested(request)
              .map(requested => Caller(principal, Calling.surface(request), requested))
          )
          .left
          .map(answers.error)
      )
      .handle((caller: Caller) =>
        (pair: (Registry.Received[I], InputStream)) =>
          Request.lend(pair._2, handlers.streamChunkSize) { request =>
            Registry.attempt(handlers.receive(declared, pair._1.value, caller, request)).left.map(answers.error)
          }
      )

  def oversized(greatest: Long): (StatusCode, Error) =
    val above =
      Undecodable.Failure.Above(sent = Undecodable.Sent("more"), greatest = Undecodable.Sent.said(greatest.toString))
    val (_, error) = answers.error(NonEmptyVector.one(Undecodable(input = Undecodable.Input("body"), failure = above)))
    (StatusCode.PayloadTooLarge, error)

  def decodeFailures: DecodeFailureHandler[Identity] = DecodeFailureHandler.pure[Identity] { context =>
    DefaultDecodeFailureHandler.respond(context).map { (refused, refusedHeaders) =>
      val (status, error) = answers.error(Undecodable.of(context))
      val response = if refused.code == StatusCode.PayloadTooLarge.code then refused else status
      ValuedEndpointOutput(statusCode.and(headers).and(Operation.json[Error]), (response, refusedHeaders, error))
    }
  }

  private def served[Op[_, _], I, O](
      catalogue: Catalogue[Op],
      handlers: Handlers[Op]^,
      declared: Op[I, O],
      transport: Response.Transport^
  ): ServerEndpoint[Any, Identity] =
    if catalogue.operation(declared).exchange.input.transfer == Input.Transfer.Streamed then
      received(catalogue, handlers, declared)
    else
      catalogue.operation(declared).exchange.output.download match
        case Some(metadata) => streamed(catalogue, handlers, declared, metadata, transport)
        case None           => ordinary(catalogue, handlers, declared)

object Registry:
  final private case class Received[I](value: I)

  private def documented[I, O](operation: Operation[I, O]): AnyEndpoint =
    if operation.exchange.input.transfer == Input.Transfer.Streamed then
      operation.endpoint
        .copy(input = operation.endpoint.input.map(value => Registry.Received(value))(_.value).and(inputStreamBody))
    else if operation.exchange.output.download.nonEmpty then
      operation.endpoint.copy(output = headers.and(inputStreamRangeBody))
    else operation.endpoint

  private def parameters(endpoint: AnyEndpoint): Undecodable.Parameters =
    Undecodable.Parameters.of(Vector(endpoint.securityInput, endpoint.input))

  private def admitted(parameters: Undecodable.Parameters, request: ServerRequest): Either[Problems, Unit] =
    Undecodable.Parameters.refused(parameters, request.queryParameters.toMultiSeq.map(_._1).toVector).toLeft(())

  private def attempt[A](work: => Either[Problems, A]): Either[Problems, A] =
    try work
    catch case raised: Problem.Raised => Left(raised.problems)

  private def offers[Op[_, _], I, O](catalogue: Catalogue[Op], declared: Op[I, O], surface: Surface): Boolean =
    catalogue.operation(declared).surfaces.offered.contains(surface)

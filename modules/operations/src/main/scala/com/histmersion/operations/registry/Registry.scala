package com.histmersion.operations.registry

import com.histmersion.api.kernel.operation.{Catalogue, Command, Operation, Surface}
import com.histmersion.api.kernel.problem.Error
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.operations.grant.Authorizer
import sttp.shared.Identity
import sttp.model.StatusCode
import sttp.tapir.server.ServerEndpoint
import sttp.tapir.server.interceptor.decodefailure.{DecodeFailureHandler, DefaultDecodeFailureHandler}
import sttp.tapir.server.model.ValuedEndpointOutput
import sttp.tapir.{extractFromRequest, headers, statusCode, AnyEndpoint}

final class Registry(authentication: Authentication, authorizer: Authorizer, answers: Answers):
  def rest[Op[_, _]](catalogue: Catalogue[Op], handlers: Handlers[Op]^): Vector[ServerEndpoint[Any, Identity]] =
    catalogue.operations.collect:
      case Catalogue.Declared(declared) if Registry.offers(catalogue, declared, Surface.Rest) =>
        served(catalogue, handlers, declared)

  def documented[Op[_, _]](catalogue: Catalogue[Op]): Vector[AnyEndpoint] =
    catalogue.operations.collect:
      case Catalogue.Declared(declared) if Registry.offers(catalogue, declared, Surface.Rest) =>
        catalogue.operation(declared).endpoint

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
      declared: Op[I, O]
  ): ServerEndpoint[Any, Identity] =
    catalogue
      .operation(declared)
      .endpoint
      .securityIn(extractFromRequest(request => request))
      .handleSecurity(request => authentication.principal(request).left.map(answers.error))
      .handle((principal: Principal) =>
        (input: I) => handlers.answer(declared, input, principal).left.map(answers.error)
      )

object Registry:
  private def offers[Op[_, _], I, O](catalogue: Catalogue[Op], declared: Op[I, O], surface: Surface): Boolean =
    catalogue.operation(declared).surfaces.offered.contains(surface)

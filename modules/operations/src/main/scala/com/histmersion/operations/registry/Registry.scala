package com.histmersion.operations.registry

import com.histmersion.api.kernel.operation.{Catalogue, Operation, Surface}
import com.histmersion.api.kernel.problem.Error
import com.histmersion.domain.kernel.principal.Principal
import sttp.shared.Identity
import sttp.tapir.server.ServerEndpoint
import sttp.tapir.server.interceptor.decodefailure.{DecodeFailureHandler, DefaultDecodeFailureHandler}
import sttp.tapir.server.model.ValuedEndpointOutput
import sttp.tapir.{extractFromRequest, statusCode, AnyEndpoint}

final class Registry(authentication: Authentication, answers: Answers):
  def rest[Op[_, _]](catalogue: Catalogue[Op], handlers: Handlers[Op]): Vector[ServerEndpoint[Any, Identity]] =
    catalogue.operations.collect:
      case Catalogue.Declared(declared) if Registry.offersRest(catalogue, declared) =>
        served(catalogue, handlers, declared)

  def documented[Op[_, _]](catalogue: Catalogue[Op]): Vector[AnyEndpoint] =
    catalogue.operations.collect:
      case Catalogue.Declared(declared) if Registry.offersRest(catalogue, declared) =>
        catalogue.operation(declared).endpoint

  def decodeFailures: DecodeFailureHandler[Identity] = DecodeFailureHandler.pure[Identity] { context =>
    DefaultDecodeFailureHandler.respond(context).map { (_, headers) =>
      val (status, error) = answers.error(Undecodable.of(context.failingInput, context.failure))
      ValuedEndpointOutput(statusCode.and(sttp.tapir.headers).and(Operation.json[Error]), (status, headers, error))
    }
  }

  private def served[Op[_, _], I, O](
      catalogue: Catalogue[Op],
      handlers: Handlers[Op],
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
  private def offersRest[Op[_, _], I, O](catalogue: Catalogue[Op], declared: Op[I, O]): Boolean =
    catalogue.operation(declared).surfaces.offered.contains(Surface.Rest)

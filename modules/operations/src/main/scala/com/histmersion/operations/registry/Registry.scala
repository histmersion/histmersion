package com.histmersion.operations.registry

import com.histmersion.api.kernel.operation.{Catalogue, Surface}
import com.histmersion.domain.kernel.principal.Principal
import sttp.shared.Identity
import sttp.tapir.extractFromRequest
import sttp.tapir.server.ServerEndpoint

final class Registry(authentication: Authentication, answers: Answers):
  def rest[Op[_, _]](catalogue: Catalogue[Op], handlers: Handlers[Op]): Vector[ServerEndpoint[Any, Identity]] =
    catalogue.operations.collect:
      case Catalogue.Declared(declared) if catalogue.operation(declared).surfaces.offered.contains(Surface.Rest) =>
        served(catalogue, handlers, declared)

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

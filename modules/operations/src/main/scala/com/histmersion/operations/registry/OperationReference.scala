package com.histmersion
package operations.registry

import api.kernel.operation.{Command, Operation, Surfaces}

import sttp.tapir.AnyEndpoint

final case class OperationReference(
    id: Operation.Id,
    command: Command,
    surfaces: Surfaces,
    endpoint: Option[AnyEndpoint]
)

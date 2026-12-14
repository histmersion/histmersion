package com.histmersion
package operations.registry

import api.kernel.operation.Surface

import sttp.tapir.AttributeKey
import sttp.tapir.model.ServerRequest

private[registry] object Calling:
  private val key: AttributeKey[Surface] = AttributeKey[Surface]

  def mcp(request: ServerRequest): ServerRequest = request.attribute(key, Surface.Mcp)
  def surface(request: ServerRequest): Surface = request.attribute(key).getOrElse(Surface.Rest)

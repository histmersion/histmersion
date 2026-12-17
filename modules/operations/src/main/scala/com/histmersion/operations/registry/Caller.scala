package com.histmersion
package operations.registry

import api.kernel.creator.Creation
import api.kernel.operation.Surface
import domain.kernel.principal.Principal

final case class Caller(principal: Principal, surface: Surface, requested: Creation.Requested)

object Caller:
  def direct(principal: Principal): Caller =
    Caller(principal = principal, surface = Surface.Rest, requested = Creation.Requested.unstated)

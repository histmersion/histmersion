package com.histmersion
package operations.registry

import api.kernel.operation.Surface
import domain.kernel.principal.Principal

final case class Caller(principal: Principal, surface: Surface)

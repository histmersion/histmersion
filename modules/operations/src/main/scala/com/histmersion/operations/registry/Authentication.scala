package com.histmersion.operations.registry

import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.kernel.problem.Problems
import sttp.tapir.model.ServerRequest

trait Authentication:
  def principal(request: ServerRequest): Either[Problems, Principal]
  def reached(request: ServerRequest): Either[Problems, Unit]

package com.histmersion.server

import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.operations.grant.{Authorizer, Grant}

final class ServerPolicy extends Authorizer.Policy:
  def permits(principal: Principal): Set[Grant.Name] = principal match
    case Principal.Local | Principal.Person(_) => Grant.all.map(_.name).toSet
    case Principal.Anonymous                   => Set(Grant.InstanceRead.name)

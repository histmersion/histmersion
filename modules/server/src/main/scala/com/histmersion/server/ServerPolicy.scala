package com.histmersion.server

import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.operations.grant.{Authorizer, Grant}
import com.histmersion.util.settings.Roles

final class ServerPolicy(roles: Roles) extends Authorizer.Policy:
  def permits(principal: Principal): Set[Grant.Name] =
    val role = principal match
      case Principal.Local | Principal.Person(_) => roles.trusted
      case Principal.Anonymous                   => roles.anonymous
    val held = role.among(ServerPolicy.known)
    Grant.all.map(_.name).filter(name => held.contains(ServerPolicy.permission(name))).toSet

object ServerPolicy:
  def known: Set[Roles.Permission] = Grant.all.map(grant => permission(grant.name)).toSet

  private def permission(name: Grant.Name): Roles.Permission = Roles.Permission.lift.carried(name)

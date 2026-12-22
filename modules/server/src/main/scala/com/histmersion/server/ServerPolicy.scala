package com.histmersion
package server

import domain.kernel.principal.Principal
import operations.grant.{Authorizer, Grant}
import util.settings.{Roles, SystemRoles}

final class ServerPolicy(roles: Roles, system: SystemRoles) extends Authorizer.Policy:
  def permits(principal: Principal): Set[Grant.Name] =
    val role = principal match
      case Principal.Local | Principal.Person(_) => roles.trusted
      case Principal.Anonymous                   => roles.anonymous
      case Principal.System(lent)                => system.of(lent)
    val held = role.among(ServerPolicy.known)
    Grant.all.map(_.name).filter(name => held.contains(ServerPolicy.permission(name))).toSet

object ServerPolicy:
  def known: Set[Roles.Permission] = Grant.all.map(grant => permission(grant.name)).toSet

  private def permission(name: Grant.Name): Roles.Permission = Roles.Permission.lift.carried(name)

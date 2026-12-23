package com.histmersion
package server

import domain.kernel.principal.Principal
import operations.grant.{Authorizer, Grant}
import util.settings.{Roles, SystemRoles}

final class ServerPolicy(roles: Roles, system: SystemRoles) extends Authorizer.Policy:
  def permits(principal: Principal): Set[Grant.Name] =
    val held = principal match
      case Principal.Local | Principal.Person(_) => roles.trusted.among(ServerPolicy.known)
      case Principal.Delegated                   => roles.trusted.among(ServerPolicy.known) - Roles.admin
      case Principal.Anonymous                   => roles.anonymous.among(ServerPolicy.known)
      case Principal.System(lent)                => system.of(lent).among(ServerPolicy.known)
    Grant.all.map(_.name).filter(name => held.contains(ServerPolicy.permission(name))).toSet

object ServerPolicy:
  def known: Set[Roles.Permission] = Grant.all.map(grant => permission(grant.name)).toSet

  private def permission(name: Grant.Name): Roles.Permission = Roles.Permission.lift.carried(name)

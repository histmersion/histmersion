package com.histmersion
package util.settings

import domain.kernel.principal.SystemRole
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import util.nonempty.NonEmptyVector

final case class SystemRoles private (held: Map[SystemRole, Set[Roles.Permission]]):
  def of(role: SystemRole): Roles.Holds = Roles.Holds.Listed(held.getOrElse(role, Set.empty))

object SystemRoles:
  enum Problem extends KernelProblem derives CanEqual:
    case Missing(role: SystemRole)
    case Every(role: SystemRole)
    case Unknown(role: SystemRole, permission: Roles.Permission)

    def outcome: Outcome = Outcome.Usage

  def of(
      written: Map[SystemRole, Vector[Roles.Permission]],
      known: Set[Roles.Permission]
  ): Either[Problems, SystemRoles] =
    val problems = SystemRole.values.toVector.flatMap { role =>
      written.get(role) match
        case None              => Vector(Problem.Missing(role))
        case Some(permissions) =>
          permissions.collect {
            case permission if permission == Roles.Permission.every => Problem.Every(role)
            case permission if !known.contains(permission)          => Problem.Unknown(role, permission)
          }
    }
    NonEmptyVector
      .from(problems)
      .toLeft(
        SystemRoles(written.map((role: SystemRole, permissions: Vector[Roles.Permission]) => role -> permissions.toSet))
      )

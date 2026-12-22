package com.histmersion
package config.settings

import domain.kernel.principal.SystemRole
import domain.kernel.problem.Problems
import kernel.boundary.config.NewtypeConfig.given
import util.nonempty.NonEmptyVector
import util.settings.{Roles, Setting, SystemRoles}

import hearth.kindlings.sconfigderivation.ConfigReader
import org.ekrich.config.Config

final case class SystemRolesConfig(
    managers: SystemRolesConfig.Lent,
    libraryHousework: SystemRolesConfig.Lent,
    researchKinds: SystemRolesConfig.Lent,
    autopilot: SystemRolesConfig.Lent,
    housekeeping: SystemRolesConfig.Lent
) derives ConfigReader:
  def written: Map[SystemRole, Vector[Roles.Permission]] = Map(
    SystemRole.Managers -> managers.permissions,
    SystemRole.LibraryHousework -> libraryHousework.permissions,
    SystemRole.ResearchKinds -> researchKinds.permissions,
    SystemRole.Autopilot -> autopilot.permissions,
    SystemRole.Housekeeping -> housekeeping.permissions
  )

object SystemRolesConfig:
  final case class Lent(permissions: Vector[Roles.Permission]) derives ConfigReader
  final case class Agents(systemRoles: SystemRolesConfig) derives ConfigReader
  final case class RootAgents(agents: Agents) derives ConfigReader
  final case class Root(histmersion: RootAgents) derives ConfigReader

  def roles(root: Config, known: Set[Roles.Permission]): Either[Problems, SystemRoles] =
    ConfigReader[Root]
      .from(root.root)
      .left
      .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(Setting.Key("histmersion.agents.system-roles"))))
      .flatMap(read => SystemRoles.of(read.histmersion.agents.systemRoles.written, known))

package com.histmersion
package domain.kernel.principal

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

enum SystemRole(val wire: SystemRole.Wire) derives CanEqual:
  case Managers extends SystemRole(SystemRole.Wire("managers"))
  case LibraryHousework extends SystemRole(SystemRole.Wire("library-housework"))
  case ResearchKinds extends SystemRole(SystemRole.Wire("research-kinds"))
  case Autopilot extends SystemRole(SystemRole.Wire("autopilot"))
  case Housekeeping extends SystemRole(SystemRole.Wire("housekeeping"))

object SystemRole:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]

  def read(wire: Wire): Option[SystemRole] = values.find(_.wire == wire)

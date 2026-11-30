package com.histmersion
package domain.automation.autopilot

import com.histmersion.domain.automation.Goal
import io.github.iltotore.iron.constraint.any.Pure

final case class ManagedGoal(slug: Goal.Slug, status: Goal.Status.Wire, needsPlan: ManagedGoal.NeedsPlan)

object ManagedGoal:
  type NeedsPlan = NeedsPlan.T
  object NeedsPlan extends Newtype[Boolean, Pure]

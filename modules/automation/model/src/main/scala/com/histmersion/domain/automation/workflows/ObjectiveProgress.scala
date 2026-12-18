package com.histmersion
package domain.automation.workflows

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

trait ObjectiveProgress:
  def objective: ObjectiveProgress.Objective

object ObjectiveProgress:
  type Objective = Objective.T
  object Objective extends Newtype[String, Pure]

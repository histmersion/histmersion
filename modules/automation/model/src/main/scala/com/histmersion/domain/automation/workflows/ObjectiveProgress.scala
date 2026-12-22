package com.histmersion
package domain.automation.workflows

import domain.automation.subjects.{Goal, Subject}
import domain.kernel.problem.Problems
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

trait ObjectiveProgress:
  def objective: ObjectiveProgress.Objective
  def linked: Either[Problems, Map[Goal.Slug, Vector[Subject]]]
  def finished(subjects: Set[Subject]): Either[Problems, Set[Subject]]

object ObjectiveProgress:
  type Objective = Objective.T
  object Objective extends Newtype[String, Pure]

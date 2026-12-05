package com.histmersion.util.settings

import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.util.nonempty.NonEmptyVector

trait Restarter:
  def restartable: Page.Restart
  def restart(): Either[Problems, Restarter.Asked]

object Restarter:
  enum Asked derives CanEqual:
    case Restarting

  enum Problem extends KernelProblem derives CanEqual:
    case NoService

    def outcome: Outcome = this match
      case NoService => Outcome.Unavailable

  def manual: Restarter = new Restarter:
    def restartable: Page.Restart = Page.Restart.Manual
    def restart(): Either[Problems, Asked] = Left(NonEmptyVector.one(Problem.NoService))

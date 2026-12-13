package com.histmersion
package util.data.backup

import domain.kernel.problem.{Outcome, Problem, Problems}
import util.process.ExitCode

import scala.caps.SharedCapability

object Restore:
  trait Prepared extends SharedCapability:
    def run(): Either[Problems, Backup.Elapsed]

  enum Refused extends Problem derives CanEqual:
    case Reused
    case Changed(file: Backup.File)
    case ToolFailed(exit: ExitCode)
    def outcome: Outcome = this match
      case Reused | Changed(_) => Outcome.Conflict
      case ToolFailed(_)       => Outcome.Unavailable

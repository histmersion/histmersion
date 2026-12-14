package com.histmersion
package util.data.backup

import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import util.process.ExitCode

import io.github.iltotore.iron.constraint.any.Pure

import scala.caps.SharedCapability

object Restore:
  type Warning = Warning.T
  object Warning extends Newtype[String, Pure]

  final case class Completed(duration: Backup.Elapsed, warnings: Vector[Warning])

  final case class Notice(line: Warning) extends Problem derives CanEqual:
    def outcome: Outcome = Outcome.Fault

  trait Source extends SharedCapability:
    def prepare(file: Backup.File): Either[Problems, Prepared^]

  trait Prepared extends SharedCapability:
    def run(): Either[Problems, Backup.Elapsed]
    def restore(): Either[Problems, Completed] = run().map(duration => Completed(duration, Vector.empty))

  enum Refused extends Problem derives CanEqual:
    case Reused
    case Changed(file: Backup.File)
    case ToolFailed(exit: ExitCode)
    def outcome: Outcome = this match
      case Reused | Changed(_) => Outcome.Conflict
      case ToolFailed(_)       => Outcome.Unavailable

package com.histmersion
package util.data.backup

import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import util.database.Replacement
import util.process.ExitCode

import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.Positive

import java.time.Duration

import scala.annotation.tailrec
import scala.caps.SharedCapability

object Restore:
  type Warning = Warning.T
  object Warning extends Newtype[String, Pure]:
    private val harmlessCommands: Vector[String] = Vector("SET ", "COMMENT ON EXTENSION ", "CREATE SCHEMA public;")
    private val summary = "errors ignored on restore:\\s*([0-9]+)".r.unanchored

    def diagnosed(exit: ExitCode, output: Vector[Warning]): Diagnosis =
      val lines = output.map(unwrap(_).trim).filter(_.nonEmpty)
      @tailrec def loop(rest: List[String], errors: List[Vector[String]]): Vector[Vector[String]] = rest match
        case Nil                                                   => errors.reverse.toVector
        case line :: tail if line.startsWith("pg_restore: error:") =>
          val (detail, after) = tail.span(next => !next.startsWith("pg_restore:"))
          loop(after, (line +: detail.toVector) :: errors)
        case _ :: tail => loop(tail, errors)
      val errors = loop(lines.toList, Nil)
      val (harmless, harmful) = errors.partition(harmlessError)
      val counted = lines.collectFirst { case summary(count) => Option(count).flatMap(_.toIntOption) }.flatten
      val unexplained =
        exit != ExitCode(0) && (counted != Some(errors.size) || errors.isEmpty)
      val notes = lines.filter(line => line.startsWith("pg_restore: warning:") && summary.findFirstIn(line).isEmpty)
      Diagnosis(
        harmless = (harmless.map(_.mkString(" ")) ++ notes).map(carry),
        harmful = (harmful.map(_.mkString(" ")) ++ Option.when(unexplained)(lines.mkString(" ")).toVector).map(carry)
      )

    private def harmlessError(error: Vector[String]): Boolean =
      error
        .collectFirst { case line if line.startsWith("Command was:") => line.stripPrefix("Command was:").trim }
        .exists(command => harmlessCommands.exists(command.startsWith))

  final case class Diagnosis(harmless: Vector[Warning], harmful: Vector[Warning]) derives CanEqual

  type Jobs = Jobs.T
  object Jobs extends Newtype[Int, Positive]:
    private[data] def count(jobs: Jobs): Int = unwrap(jobs)

  final case class Settings(timeout: Duration, jobs: Jobs) derives CanEqual

  final case class Completed(duration: Backup.Elapsed, warnings: Vector[Warning], replaced: Option[Replacement.Name])

  final case class Notice(line: Warning) extends Problem derives CanEqual:
    def outcome: Outcome = Outcome.Fault

  final case class Kept(replaced: Replacement.Name) extends Problem derives CanEqual:
    def outcome: Outcome = Outcome.Fault

  trait Source extends SharedCapability:
    def prepare(file: Backup.File): Either[Problems, Prepared^]

  trait Prepared extends SharedCapability:
    def run(): Either[Problems, Backup.Elapsed]
    def restore(): Either[Problems, Completed] =
      run().map(duration => Completed(duration = duration, warnings = Vector.empty, replaced = None))

  enum Refused extends Problem derives CanEqual:
    case Reused
    case Changed(file: Backup.File)
    case ToolFailed(exit: ExitCode)
    case Failed(exit: ExitCode, errors: Vector[Warning])
    def outcome: Outcome = this match
      case Reused | Changed(_) => Outcome.Conflict
      case ToolFailed(_)       => Outcome.Unavailable
      case Failed(_, _)        => Outcome.Fault

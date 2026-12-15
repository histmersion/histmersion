package com.histmersion
package domain.library.ingest

import domain.kernel.problem.{Fault, Problem, Problems}
import kernel.Newtype
import kernel.boundary.converter.Conversion
import util.http.HttpProblem
import util.jobs.Job
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

object WorkerErrors:
  def of(problems: Problems): NonEmptyVector[Job.Entry] = problems.map(entry)

  private def entry(problem: Problem): Job.Entry =
    val (group, code, fields) = problem match
      case Conversion.Problem.Refused(url, status, detail) =>
        (
          "Converter",
          "Refused",
          Vector("url" -> url.toString, "status" -> status.toString, "detail" -> detail.toString)
        )
      case Conversion.Problem.Unreadable(url, detail) =>
        ("Converter", "Unreadable", Vector("url" -> url.toString, "detail" -> detail.toString))
      case HttpProblem.TimedOut(url, after) =>
        (
          "Converter",
          "TimedOut",
          Vector(
            "url" -> url.toString,
            "seconds" -> after.toString,
            "hint" -> "raise converter.seconds-per-page or converter.timeout-seconds for documents like this one"
          )
        )
      case HttpProblem.Unreachable(url, fault) =>
        (
          "Converter",
          "Unreachable",
          Vector(
            "url" -> url.toString,
            "failure" -> fault.failure.toString,
            "detail" -> fault.detail.fold("no detail")(_.toString)
          )
        )
      case HttpProblem.Malformed(url) => ("Converter", "Malformed", Vector("url" -> url.toString))
      case fault: Fault               =>
        (
          "Fault",
          "Unexpected",
          Vector("failure" -> fault.failure.toString, "detail" -> fault.detail.fold("no detail")(_.toString))
        )
      case Converter.Problem.Refused                           => ("Converter", "Refused", Vector.empty)
      case Converter.Problem.Unreadable                        => ("Converter", "Unreadable", Vector.empty)
      case Converter.Problem.OriginalMissing                   => ("Converter", "OriginalMissing", Vector.empty)
      case Converter.Problem.UnusableFigure(name, size, limit) =>
        (
          "Converter",
          "UnusableFigure",
          Vector("name" -> name.toString, "size" -> size.toString, "limit" -> limit.toString)
        )
      case ConversionService.Problem.Unconfigured => ("Converter", "Unconfigured", Vector.empty)
      case _                                      => ("Stored", "Unrecognised", Vector("text" -> problem.toString))
    val detail = fields.map((key, value) => s"$key: $value").mkString("; ")
    Job.Entry(
      Text.group(group),
      Text.code(code),
      Text.text(if detail.isEmpty then problem.toString else s"${problem.toString}; $detail")
    )

  private object Text extends Newtype[String, Pure]:
    def group(value: String): Job.Entry.Group =
      val text: T = carry(value)
      Job.Entry.Group.lift.carried(text)
    def code(value: String): Job.Entry.Case =
      val text: T = carry(value)
      Job.Entry.Case.lift.carried(text)
    def text(value: String): Job.Entry.Text =
      val text: T = carry(value)
      Job.Entry.Text.lift.carried(text)

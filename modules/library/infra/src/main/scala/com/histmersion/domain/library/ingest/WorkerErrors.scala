package com.histmersion.domain.library.ingest

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import com.histmersion.domain.kernel.problem.{Fault, Problem, Problems}
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.converter.Conversion
import com.histmersion.util.http.HttpProblem
import com.histmersion.util.jobs.Job
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure

object WorkerErrors:
  def of(problems: Problems): Vector[Job.Error] = problems.toVector.map(entry)

  private def entry(problem: Problem): Job.Error =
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
      case Converter.Problem.Refused         => ("Converter", "Refused", Vector.empty)
      case Converter.Problem.Unreadable      => ("Converter", "Unreadable", Vector.empty)
      case Converter.Problem.OriginalMissing => ("Converter", "OriginalMissing", Vector.empty)
      case _                                 => ("Stored", "Unrecognised", Vector("text" -> problem.toString))
    Job.Error(
      Text.group(group),
      Text.code(code),
      Text.data(Json.obj(fields.map((key, value) => key -> Json.fromString(value))*)),
      Text.text(problem.toString)
    )

  private object Text extends Newtype[String, Pure]:
    def group(value: String): Job.Error.Group =
      val text: T = carry(value)
      Job.Error.Group.lift.carried(text)
    def code(value: String): Job.Error.Code =
      val text: T = carry(value)
      Job.Error.Code.lift.carried(text)
    def text(value: String): Job.Error.Text =
      val text: T = carry(value)
      Job.Error.Text.lift.carried(text)
    def data(value: Json): Job.Error.Data =
      val text: T = carry(writeToString(value))
      Job.Error.Data.lift.carried(text)

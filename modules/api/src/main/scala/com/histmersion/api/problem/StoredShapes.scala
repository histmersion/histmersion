package com.histmersion
package api
package problem

import util.problem.Problem
import util.problem.Problem.{Stored, Upstream}
import util.problem.Text.word
import com.histmersion.lint.{atBoundary, BoundaryKind}
import com.histmersion.lint.{tolerated, LintRule}

@atBoundary(
  BoundaryKind.Json,
  "reads the text a master version stored where a problem is kept back as its case, or keeps it whole"
)
object StoredShapes:

  val Interrupted = "interrupted"

  val Drained = "stopped while the autopilot drains: it resumes once the drain is lifted"

  val NotAsked = "not asked this sweep — "

  private[problem] val Details: Vector[(String, Problem)] = Vector(
    Interrupted -> Problem.Run.Interrupted,
    "paused on request" -> Problem.Run.Paused(Problem.Run.PauseReason.Requested, None),
    "paused before it started" -> Problem.Run.Unstarted,
    "the upload is no longer held by this process" -> Problem.Run.UploadUnheld
  )

  def read(stored: String): Problem =
    if stored == Interrupted then Problem.Run.Interrupted
    else if stored == Drained then Problem.Run.Draining(None)
    else if stored.startsWith(NotAsked) then Upstream.Unasked(detail(stored.drop(NotAsked.length)))
    else
      Problem.Run.PauseCause.values
        .find(c => stored.startsWith(s"${c.word}: "))
        .fold(unrecognised(stored))(c => Problem.Run.Halted(c, detail(stored.drop(c.word.length + 2))))

  def exhaustedRole(detail: String): Option[Problem.Run.Role] =
    val at = detail.indexOf(AllModelsFor)
    Option.when(at >= 0)(detail.drop(at + AllModelsFor.length)).flatMap { afterLead =>
      val role = afterLead.takeWhile(_ != ' ')
      Option.when(role.nonEmpty && afterLead.drop(role.length).startsWith(" are "))(Problem.Run.Role(s"$role"))
    }

  private val AllModelsFor = "all models for role "

  private def detail(text: String): Problem =
    Details.collectFirst { case (`text`, problem) => problem }.getOrElse(unrecognised(text))

  @tolerated(LintRule.G60Unrecognised, "pending G60 (only the stored column's reader builds Unrecognised)")
  private def unrecognised(text: String): Problem = Stored.Unrecognised(Stored.Text(s"$text"))

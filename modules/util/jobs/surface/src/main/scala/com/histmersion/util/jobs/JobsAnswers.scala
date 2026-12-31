package com.histmersion
package util.jobs

import api.kernel.problem.Problem as WireProblem

import Job.Control

object JobsAnswers:
  def wire(problem: MergeApplyRuns.Refused): WireProblem = problem match
    case MergeApplyRuns.Refused.Busy =>
      entry(
        WireProblem.Case("MergeApplyBusy"),
        WireProblem.Text("a merge apply is still running; follow its job before applying again")
      )

  def wire(problem: Job.Problem): WireProblem = problem match
    case Job.Problem.Missing(_) | Job.Problem.MissingText(_) =>
      entry(WireProblem.Case("Missing"), WireProblem.Text("the job does not exist"))
    case Job.Problem.Moved(_) =>
      entry(WireProblem.Case("Moved"), WireProblem.Text("the job moved on; look again"))
    case Job.Problem.Disallowed(_) =>
      entry(WireProblem.Case("Disallowed"), WireProblem.Text("the job cannot make that transition"))
    case Job.Problem.MalformedDetail(_) =>
      entry(
        WireProblem.Case("MalformedDetail"),
        WireProblem.Text("the stored job detail cannot be read; it has been preserved for inspection")
      )
    case Job.Problem.UnknownStatus(_) =>
      entry(
        WireProblem.Case("UnknownStatus"),
        WireProblem.Text("status is one of queued, running, paused, done, failed or cancelled")
      )
    case Job.Problem.UnreadableCursor(_) =>
      entry(
        WireProblem.Case("UnreadableCursor"),
        WireProblem.Text("before takes the cursor a page of jobs gave, unchanged")
      )
    case Job.Problem.UnreadableBound(_) =>
      entry(
        WireProblem.Case("UnreadableBound"),
        WireProblem.Text("since and until take a date, an ISO instant or 7d / 12h / 30m ago")
      )

  def wire(problem: Control.Problem): WireProblem = problem match
    case Control.Problem.Refused(_, _, reason) =>
      reason match
        case Control.Refusal.NotStoppable =>
          entry(
            WireProblem.Case("NotStoppable"),
            WireProblem.Text("this kind of job runs in one piece and cannot be stopped")
          )
        case Control.Refusal.Ended =>
          entry(WireProblem.Case("Ended"), WireProblem.Text("the job has ended"))
        case Control.Refusal.AlreadyPaused =>
          entry(WireProblem.Case("AlreadyPaused"), WireProblem.Text("the job is already paused"))
        case Control.Refusal.NotStarted =>
          entry(WireProblem.Case("NotStarted"), WireProblem.Text("the job has not started yet"))
        case Control.Refusal.NotPaused =>
          entry(WireProblem.Case("NotPaused"), WireProblem.Text("the job is not paused"))
        case Control.Refusal.PausedBeforeRestart =>
          entry(
            WireProblem.Case("PausedBeforeRestart"),
            WireProblem.Text("the job was paused before this server started and cannot be resumed here")
          )
        case Control.Refusal.Stopping =>
          entry(WireProblem.Case("Stopping"), WireProblem.Text("the job is already stopping"))
        case Control.Refusal.Busy =>
          entry(
            WireProblem.Case("Busy"),
            WireProblem.Text("another job of this kind is queued or running; try again when it finishes")
          )

  private def entry(problemCase: WireProblem.Case, text: WireProblem.Text): WireProblem =
    WireProblem(WireProblem.Group("job"), problemCase, text)

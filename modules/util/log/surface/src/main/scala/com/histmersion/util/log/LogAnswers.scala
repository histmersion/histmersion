package com.histmersion
package util.log

import api.kernel.problem.Problem as WireProblem

object LogAnswers:
  def wire(problem: LogProblem): WireProblem = problem match
    case LogProblem.UnreadableTrace(_) =>
      entry(
        WireProblem.Case("UnreadableTrace"),
        WireProblem.Text("a trace is the UUID an answer's Histmersion-Trace names")
      )
    case LogProblem.UnreadableBound(_) =>
      entry(
        WireProblem.Case("UnreadableBound"),
        WireProblem.Text("a time bound is an ISO instant, a date, or 7d / 12h / 30m ago")
      )
    case LogProblem.UnreadableCursor(_) =>
      entry(WireProblem.Case("UnreadableCursor"), WireProblem.Text("the cursor is not one a page of the log gave"))
    case LogProblem.UnknownKind(_) =>
      entry(
        WireProblem.Case("UnknownKind"),
        WireProblem.Text(
          "the kind is one of RequestAnswered, RequestAbandoned, RequestsCounted, ProviderCalled, Written, " +
            "ProblemRaised, Lost, " +
            "ToolCalled, WritesCounted"
        )
      )
    case LogProblem.UnknownStore(_) =>
      entry(WireProblem.Case("UnknownStore"), WireProblem.Text("the log is read from the database or the file"))
    case LogProblem.Unrecorded(_) =>
      entry(WireProblem.Case("Unrecorded"), WireProblem.Text("no problem with this id is in the log"))
    case LogProblem.Unnamed(_) =>
      entry(WireProblem.Case("Unnamed"), WireProblem.Text("a log file's name is not a name the log's folder can hold"))

  private def entry(problemCase: WireProblem.Case, text: WireProblem.Text): WireProblem =
    WireProblem(WireProblem.Group("log"), problemCase, text)

package com.histmersion.util.basemap

import com.histmersion.api.kernel.problem.Problem as WireProblem
import com.histmersion.kernel.boundary.text.Show.shown

object BasemapAnswers:
  def wire(problem: Basemap.Problem): WireProblem = problem match
    case Basemap.Problem.UnknownLayer(unknown, available) =>
      entry(
        WireProblem.Case("UnknownLayer"),
        Basemap.Text.lifted(
          s"unknown basemap layer ${unknown.shown} (available: ${available.map(_.shown).mkString(", ")})"
        )
      )
    case Basemap.Problem.Undownloaded(layer, command) =>
      entry(
        WireProblem.Case("Undownloaded"),
        Basemap.Text.lifted(s"${layer.shown} is not downloaded; run ${command.shown}")
      )
    case Basemap.Problem.Cancelled(layer) =>
      entry(WireProblem.Case("Cancelled"), Basemap.Text.lifted(s"the ${layer.shown} basemap fetch was cancelled"))
    case Basemap.Problem.Offline(layer) =>
      entry(WireProblem.Case("Offline"), Basemap.Text.lifted(s"the ${layer.shown} basemap provider is unavailable"))
    case Basemap.Problem.Busy(_) =>
      entry(WireProblem.Case("Busy"), Basemap.Text("a basemap fetch is queued or running; wait for it to finish"))
    case Basemap.Problem.MissingSource(layer) =>
      entry(
        WireProblem.Case("MissingSource"),
        Basemap.Text.lifted(s"no source is configured for basemap layer ${layer.shown}")
      )
    case Basemap.Problem.FetchRefused(_, _) =>
      entry(WireProblem.Case("FetchRefused"), Basemap.Text("the basemap source was refused by the network policy"))
    case Basemap.Problem.FetchFailed(_, _, _) =>
      entry(WireProblem.Case("FetchFailed"), Basemap.Text("the basemap source could not be fetched"))
    case Basemap.Problem.UnreadablePath(_, damage) =>
      entry(WireProblem.Case("UnreadablePath"), damage)
    case Basemap.Problem.Space(need, free, minimum) =>
      entry(
        WireProblem.Case("Space"),
        Basemap.Text.lifted(
          s"the basemap needs ${need.shown} bytes and must leave ${minimum.shown} free; ${free.shown} bytes are available"
        )
      )

  private def entry(problemCase: WireProblem.Case, text: Basemap.Text): WireProblem =
    WireProblem(WireProblem.Group("basemap"), problemCase, WireProblem.Text.lift.carried(text))

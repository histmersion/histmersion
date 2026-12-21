package com.histmersion
package server

import config.settings.Layers
import domain.automation.agents.{Engine, RunService, RunSteps}
import util.http.Http
import util.jobs.RunJobs
import util.runtime.{Graph, Hot}

import scala.caps.SharedCapability

final class RunGenerations(graph: Graph[Layers, Http^{}], programs: RunGenerations.Programs) extends Engine.Workflows:
  def pipelines: Set[RunJobs.Pipeline] = programs.pipelines
  def run(record: RunService.Record, steps: RunSteps): Either[RunSteps.Halt, Unit] =
    graph.pinned(programs.run(record, steps))

object RunGenerations:
  trait Programs extends SharedCapability:
    def pipelines: Set[RunJobs.Pipeline]
    def run(record: RunService.Record, steps: RunSteps)(using Hot.Pinned): Either[RunSteps.Halt, Unit]

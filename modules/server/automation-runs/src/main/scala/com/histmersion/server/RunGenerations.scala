package com.histmersion
package server

import config.settings.Layers
import domain.automation.agents.{Engine, RunService, RunSteps}
import domain.kernel.problem.Problems
import util.http.Http
import util.jobs.RunJobs
import util.runtime.{Graph, Hot}

import scala.caps.SharedCapability

final class RunGenerations(graph: Graph[Layers, Http^{}], programs: RunGenerations.Programs) extends Engine.Workflows:
  def pipelines: Set[RunJobs.Pipeline] = programs.pipelines
  override def validate(request: RunService.Request): Either[Problems, RunService.Request] =
    programs.validate(request)
  override def version(pipeline: RunJobs.Pipeline): Option[RunJobs.Version] = programs.version(pipeline)
  override def queued(record: RunService.Record): Either[Problems, Option[Engine.Admission]] =
    graph.retain(Graph.Ticket.lift.carried(record.row.id)).map(receipt => Some(Engine.Admission.lift.carried(receipt)))
  override def released(record: RunService.Record, receipt: Option[Engine.Admission]): Unit =
    receipt.foreach(held => graph.forget(Graph.Ticket.lift.carried(record.row.id), Graph.Receipt.lift.carried(held)))
  override def recovered(): Unit = graph.forgetQueued()
  def run(record: RunService.Record, steps: RunSteps): Either[RunSteps.Halt, Unit] =
    graph.retained(Graph.Ticket.lift.carried(record.row.id))(programs.run(record, steps))

object RunGenerations:
  trait Programs extends SharedCapability:
    def pipelines: Set[RunJobs.Pipeline]
    def validate(request: RunService.Request): Either[Problems, RunService.Request] = Right(request)
    def version(pipeline: RunJobs.Pipeline): Option[RunJobs.Version] =
      val _ = pipeline
      None
    def run(record: RunService.Record, steps: RunSteps)(using Hot.Pinned): Either[RunSteps.Halt, Unit]

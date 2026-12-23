package com.histmersion
package domain.automation.agents

import domain.automation.workflows.WorkflowDefinition
import domain.kernel.problem.Problems
import util.jobs.RunJobs

import hearth.kindlings.optics.syntax.*

import scala.caps.SharedCapability

trait RunAdmission extends SharedCapability:
  def admitted(
      request: RunService.Request,
      definitions: Vector[WorkflowDefinition]
  ): Either[Problems, RunService.Request]

object RunAdmission:
  def apply(targets: Targets, models: Models, options: RunOptions.Reader): RunAdmission =
    Checked(targets, models, options)

  def open: RunAdmission = new RunAdmission:
    def admitted(
        request: RunService.Request,
        definitions: Vector[WorkflowDefinition]
    ): Either[Problems, RunService.Request] = Right(request)

  trait Targets extends SharedCapability:
    def canonical(
        kind: WorkflowDefinition.Target,
        presence: WorkflowDefinition.Presence,
        target: RunJobs.Target
    ): Either[Problems, RunJobs.Target]
    def goal(named: RunJobs.Goal): Either[Problems, RunJobs.Goal]

  trait Models extends SharedCapability:
    def usable(request: RunService.Request, role: AgentRole, options: RunOptions): Either[Problems, Unit]

  object Models:
    def unchecked: Models = new Models:
      def usable(request: RunService.Request, role: AgentRole, options: RunOptions): Either[Problems, Unit] = Right(())

  def roles(definition: WorkflowDefinition, options: RunOptions): Vector[AgentRole] =
    (definition.roles ++ options.modelFor.map(_.role)).distinct

  final private class Checked(targets: Targets, models: Models, options: RunOptions.Reader) extends RunAdmission:
    def admitted(
        request: RunService.Request,
        definitions: Vector[WorkflowDefinition]
    ): Either[Problems, RunService.Request] =
      definitions
        .filter(definition => RunJobs.Pipeline.lift.carried(definition.id) == request.pipeline)
        .foldLeft[Either[Problems, RunService.Request]](Right(request))((before, definition) =>
          before.flatMap(admittedBy(_, definition))
        )

    private def admittedBy(
        request: RunService.Request,
        definition: WorkflowDefinition
    ): Either[Problems, RunService.Request] =
      for
        read <- options.read(request.params)
        target <- targets.canonical(definition.target, definition.presence, request.target)
        goal <- request.specification.goal.fold[Either[Problems, Option[RunJobs.Goal]]](Right(None))(named =>
          targets.goal(named).map(Some(_))
        )
        _ <- roles(definition, read).foldLeft[Either[Problems, Unit]](Right(()))((done, role) =>
          done.flatMap(_ => models.usable(request, role, read))
        )
      yield request.modify(_.target).setTo(target).modify(_.specification.goal).setTo(goal)

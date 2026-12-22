package com.histmersion
package domain.automation.managers.hints

import domain.automation.agents.{AgentDefinition, AgentRole, Checkpoint, RunProgram, RunService, RunSteps}
import domain.automation.managers.Manager
import domain.automation.subjects.Goal
import domain.automation.workflows.{ManagerKindDefinition, WorkflowDefinition}
import domain.kernel.creator.Creator
import domain.kernel.problem.Problems
import kernel.Newtype
import util.jobs.RunJobs

import io.github.iltotore.iron.constraint.any.Pure

import scala.caps.SharedCapability

final class HintReading(
    owner: HintReading.Owner,
    planner: HintReading.Planner,
    codecs: HintReading.Codecs
) extends RunProgram:
  def pipeline: RunJobs.Pipeline = RunJobs.Pipeline.lift.carried(HintReading.definition.id)
  def version: RunJobs.Version = RunJobs.Version.lift.carried(HintReading.definition.version)

  def run(record: RunService.Record, steps: RunSteps, models: RunProgram.Models^)(using
      Creator
  ): Either[RunSteps.Halt, Unit] =
    for
      loaded <- steps.code(Checkpoint.Name("load"), codecs.loaded)(_ => owner.load(record))
      proposed <- steps.restored(Checkpoint.Name("propose"), codecs.proposed)(planner.propose(record, loaded, models))
      attribution <- steps
        .answered(
          Checkpoint.Name("propose"),
          AgentDefinition.HintReader.name,
          Creator.Plugin("engine"),
          Creator.Workflow("hint-effect")
        )
        .left
        .map(RunSteps.Halt.Fail(_))
      line <- steps.code(Checkpoint.Name("record"), codecs.line) { writes =>
        owner.record(record, loaded, proposed, writes)(using attribution)
      }
      _ <- steps.code(Checkpoint.Name("close"), codecs.line) { _ =>
        steps.observations.finished(line, None).map(_ => line)
      }
    yield ()

object HintReading:
  def definition: WorkflowDefinition = Definition()

  final private class Definition extends WorkflowDefinition:
    def id: WorkflowDefinition.Id = WorkflowDefinition.Id("hint-effect")
    def version: WorkflowDefinition.Version = WorkflowDefinition.Version(1)
    def target: WorkflowDefinition.Target = WorkflowDefinition.Target.Manager
    def roles: Vector[AgentRole] = Vector(AgentRole.Planner)
    def definitions: Vector[AgentDefinition[?]] = Vector(AgentDefinition.HintReader)
    def description: WorkflowDefinition.Description = WorkflowDefinition.Description(
      "read one hint a person gave a manager and propose the structured action it asks for; nothing applies until a person approves it"
    )

  final case class Loaded(
      manager: Manager.Id,
      kind: ManagerKindDefinition.Kind,
      goal: Option[Goal.Slug],
      hint: Manager.Hint.Id,
      text: Manager.Hint.Text,
      item: Option[Manager.Item.Target],
      items: Vector[Line],
      known: Vector[Manager.Item.Target],
      settings: Line
  ) derives CanEqual

  type Line = Line.T
  object Line extends Newtype[String, Pure]:
    def progress(line: Line): RunJobs.Progress = RunJobs.Progress.lift.carried(line)

  trait Planner extends SharedCapability:
    def propose(
        record: RunService.Record,
        loaded: Loaded,
        models: RunProgram.Models^
    ): Either[RunSteps.Halt, HintProposals.Proposed]

  trait Owner:
    def load(record: RunService.Record): Either[Problems, Loaded]
    def record(
        record: RunService.Record,
        loaded: Loaded,
        proposed: HintProposals.Proposed,
        writes: RunSteps.Writes
    )(using Creator): Either[Problems, RunJobs.Progress]

  trait Codecs:
    def answer: RunSteps.Codec[HintProposals.Answer]
    def loaded: RunSteps.Codec[Loaded]
    def proposed: RunSteps.Codec[HintProposals.Proposed]
    def line: RunSteps.Codec[RunJobs.Progress]

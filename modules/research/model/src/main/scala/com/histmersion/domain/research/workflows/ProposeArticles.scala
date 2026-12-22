package com.histmersion
package domain.research.workflows

import domain.automation.agents.{AgentDefinition, AgentRole, Checkpoint, RunProgram, RunService, RunSteps}
import domain.automation.goals.StoredGoal
import domain.automation.models.ModelStep
import domain.automation.subjects.{Approval, Goal, OpenWork, Proposal}
import domain.automation.workflows.WorkflowDefinition
import domain.kernel.creator.Creator
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.Newtype
import util.jobs.RunJobs

import io.github.iltotore.iron.constraint.any.Pure

import java.time.Duration

import scala.caps.SharedCapability

final class ProposeArticles(
    owner: ProposeArticles.Owner,
    planner: ProposeArticles.Planner,
    codecs: ProposeArticles.Codecs
) extends RunProgram:
  def pipeline: RunJobs.Pipeline = RunJobs.Pipeline.lift.carried(ProposeArticles.definition.id)
  def version: RunJobs.Version = RunJobs.Version.lift.carried(ProposeArticles.definition.version)

  def run(record: RunService.Record, steps: RunSteps, models: RunProgram.Models^)(using
      Creator
  ): Either[RunSteps.Halt, Unit] =
    for
      loaded <- steps.code(Checkpoint.Name("load"), codecs.loaded)(_ => owner.load(record))
      plan <- steps.restored(Checkpoint.Name("propose"), codecs.plan)(planner.propose(record, loaded, models))
      attribution <- steps
        .answered(
          Checkpoint.Name("propose"),
          AgentDefinition.ArticlePlanner.name,
          Creator.Plugin("engine"),
          Creator.Workflow("propose-articles")
        )
        .left
        .map(RunSteps.Halt.Fail(_))
      recorded <- steps.code(Checkpoint.Name("record"), codecs.recorded) { writes =>
        owner.record(record, plan, writes)(using attribution)
      }
      _ <- steps.code(Checkpoint.Name("close"), codecs.closed) { writes =>
        owner.close(record, plan, recorded, writes, steps.observations)
      }
    yield ()

object ProposeArticles:
  final case class Settings(
      maxArticles: ArticlePlanning.Count,
      minSources: ArticlePlanning.Count,
      maxOverlap: ArticlePlanning.Share,
      vocabulary: ArticlePlanning.Count,
      overlapSources: ArticlePlanning.Count,
      steps: ModelStep.Limits,
      limit: Duration
  )

  object Step:
    def load: Checkpoint.Name = Checkpoint.Name("load")
    def propose: Checkpoint.Name = Checkpoint.Name("propose")
    def record: Checkpoint.Name = Checkpoint.Name("record")
    def close: Checkpoint.Name = Checkpoint.Name("close")

  def definition: WorkflowDefinition = Definition()

  final private class Definition extends WorkflowDefinition:
    def id: WorkflowDefinition.Id = WorkflowDefinition.Id("propose-articles")
    def version: WorkflowDefinition.Version = WorkflowDefinition.Version(1)
    def target: WorkflowDefinition.Target = WorkflowDefinition.Target.Goal
    def roles: Vector[AgentRole] = Vector(AgentRole.Planner)
    def definitions: Vector[AgentDefinition[?]] = Vector(AgentDefinition.ArticlePlanner)
    def description: WorkflowDefinition.Description = WorkflowDefinition.Description(
      "propose the articles a research area should have, each with a slug, title and filter; code checks every slug is free, every filter returns enough sources and none overlaps an article of the area by half, and a person ALWAYS approves the plan before the seeding manager compiles them"
    )

  final case class Loaded(
      slug: Goal.Slug,
      title: Goal.Title,
      notes: Option[StoredGoal.Notes],
      tags: Vector[StoredGoal.Tag],
      regions: Vector[StoredGoal.Region],
      periodStart: Option[Year],
      periodEnd: Option[Year],
      articles: Vector[ArticlePlanning.Existing],
      queries: Vector[OpenWork.Text],
      topics: Vector[OpenWork.Text],
      vocabulary: Vector[OpenWork.Text]
  ) derives CanEqual

  type Line = Line.T
  object Line extends Newtype[String, Pure]

  final case class Recorded(approval: Option[Approval.Id], line: Line) derives CanEqual

  trait Planner extends SharedCapability:
    def propose(
        record: RunService.Record,
        loaded: Loaded,
        models: RunProgram.Models^
    ): Either[RunSteps.Halt, Proposal.Planned]

  trait Planned:
    def planned(area: Vector[Goal.Slug]): Either[Problems, Vector[ArticlePlanning.Existing]]

  object Planned:
    def none: Planned = new Planned:
      def planned(area: Vector[Goal.Slug]): Either[Problems, Vector[ArticlePlanning.Existing]] = Right(Vector.empty)

  trait Owner:
    def load(record: RunService.Record): Either[Problems, Loaded]
    def record(record: RunService.Record, plan: Proposal.Planned, writes: RunSteps.Writes)(using
        Creator
    ): Either[Problems, Recorded]
    def close(
        record: RunService.Record,
        plan: Proposal.Planned,
        recorded: Recorded,
        writes: RunSteps.Writes,
        observations: RunSteps.Observations
    )(using Creator): Either[Problems, RunJobs.Progress]

  trait Codecs:
    def loaded: RunSteps.Codec[Loaded]
    def plan: RunSteps.Codec[Proposal.Planned]
    def recorded: RunSteps.Codec[Recorded]
    def closed: RunSteps.Codec[RunJobs.Progress]

package com.histmersion
package domain.automation.goals

import domain.automation.agents.{AgentDefinition, AgentRole, Checkpoint, RunApprovals, RunProgram, RunService, RunSteps}
import domain.automation.approvals.ApprovalService
import domain.automation.models.ModelStep
import domain.automation.subjects.{Goal, OpenWork}
import domain.automation.workflows.WorkflowDefinition
import domain.kernel.creator.Creator
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.Newtype
import util.jobs.RunJobs

import io.github.iltotore.iron.constraint.any.Pure

import java.time.Duration

import scala.caps.SharedCapability

final class GoalPlanning(
    owner: GoalPlanning.Owner,
    planner: GoalPlanning.Planner,
    upstream: GoalPlanning.Upstream,
    codecs: GoalPlanning.Codecs
) extends RunProgram:
  def pipeline: RunJobs.Pipeline = RunJobs.Pipeline.lift.carried(GoalPlanning.definition.id)
  def version: RunJobs.Version = RunJobs.Version.lift.carried(GoalPlanning.definition.version)

  def run(record: RunService.Record, steps: RunSteps, models: RunProgram.Models^)(using
      Creator
  ): Either[RunSteps.Halt, Unit] =
    for
      loaded <- steps.code(Checkpoint.Name("load"), codecs.loaded)(_ => owner.load(record))
      proposed <- steps.restored(Checkpoint.Name("propose"), codecs.proposed)(planner.propose(record, loaded, models))
      plan <- steps.fetched(Checkpoint.Name("verify"), codecs.plan)(_ => Right(upstream.verify(record, proposed))) {
        (plan, _) =>
          plan.dropped
            .foldLeft[Either[Problems, Unit]](Right(())) { (before, reason) =>
              before.flatMap(_ => steps.observations.warning(GoalPlanning.Text.warning(reason)))
            }
            .map(_ => plan)
      }
      attribution <- steps
        .answered(
          Checkpoint.Name("propose"),
          AgentDefinition.GoalPlanner.name,
          Creator.Plugin("engine"),
          Creator.Workflow("plan-goal")
        )
        .left
        .map(RunSteps.Halt.Fail(_))
      _ <-
        if plan.subGoals.isEmpty && plan.queries.isEmpty && plan.works.isEmpty then
          steps
            .code(Checkpoint.Name("close"), codecs.closed) { writes =>
              owner.empty(record, plan, writes, steps.observations)(using attribution)
            }
            .map(_ => ())
        else
          for
            decided <- steps.approval(
              Checkpoint.Name("approve"),
              codecs.decided,
              owner.approval(record, plan),
              mode = RunApprovals.Mode.Manual
            )(using
              attribution
            )
            _ <- steps.code(Checkpoint.Name("apply"), codecs.applied) { writes =>
              owner.apply(record, plan, decided, writes, steps.observations)(using attribution)
            }
          yield ()
    yield ()

object GoalPlanning:
  private object Text extends Newtype[String, Pure]:
    def warning(reason: OpenWork.Text): RunJobs.Warning =
      RunJobs.Warning.lift.carried(carry(s"verify: ${unwrap(lift.carried(reason))}"))

  final case class Settings(caps: PlanGoal.Caps, steps: ModelStep.Limits, limit: Duration)

  def definition: WorkflowDefinition = Definition()

  final private class Definition extends WorkflowDefinition:
    def id: WorkflowDefinition.Id = WorkflowDefinition.Id("plan-goal")
    def version: WorkflowDefinition.Version = WorkflowDefinition.Version(1)
    def target: WorkflowDefinition.Target = WorkflowDefinition.Target.Goal
    def roles: Vector[AgentRole] = Vector(AgentRole.Planner)
    def definitions: Vector[AgentDefinition[?]] = Vector(AgentDefinition.GoalPlanner)
    def description: WorkflowDefinition.Description = WorkflowDefinition.Description(
      "propose sub-goals, search queries and candidate works (DOIs checked upstream by code) for one goal; nothing is created until a person approves the plan"
    )

  final case class Loaded(
      slug: Goal.Slug,
      title: Goal.Title,
      notes: Option[StoredGoal.Notes],
      tags: Vector[StoredGoal.Tag],
      regions: Vector[StoredGoal.Region],
      periodStart: Option[Year],
      periodEnd: Option[Year],
      children: Vector[OpenWork.Text],
      queries: Vector[OpenWork.Text],
      linked: Vector[OpenWork.Text],
      topics: Vector[OpenWork.Text],
      tags0: Vector[OpenWork.Text]
  ) derives CanEqual

  final case class Applied(
      line: RunJobs.Progress,
      created: GoalPlanService.Count,
      linked: GoalPlanService.Count,
      queued: GoalPlanService.Count
  ) derives CanEqual

  trait Planner extends SharedCapability:
    def propose(
        record: RunService.Record,
        loaded: Loaded,
        models: RunProgram.Models^
    ): Either[RunSteps.Halt, PlanGoal.Proposed]

  trait Upstream extends SharedCapability:
    def verify(record: RunService.Record, proposed: PlanGoal.Proposed): OpenWork.Plan

  trait Owner:
    def load(record: RunService.Record): Either[Problems, Loaded]
    def approval(record: RunService.Record, plan: OpenWork.Plan): ApprovalService.Proposed
    def empty(
        record: RunService.Record,
        plan: OpenWork.Plan,
        writes: RunSteps.Writes,
        observations: RunSteps.Observations
    )(using Creator): Either[Problems, RunJobs.Progress]
    def apply(
        record: RunService.Record,
        plan: OpenWork.Plan,
        decision: RunApprovals.Decided,
        writes: RunSteps.Writes,
        observations: RunSteps.Observations
    )(using Creator): Either[Problems, Applied]

  trait Codecs:
    def answer: RunSteps.Codec[PlanGoal.Answer]
    def loaded: RunSteps.Codec[Loaded]
    def proposed: RunSteps.Codec[PlanGoal.Proposed]
    def plan: RunSteps.Codec[OpenWork.Plan]
    def decided: RunSteps.Codec[RunApprovals.Decided]
    def applied: RunSteps.Codec[Applied]
    def closed: RunSteps.Codec[RunJobs.Progress]

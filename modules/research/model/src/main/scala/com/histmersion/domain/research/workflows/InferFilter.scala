package com.histmersion
package domain.research.workflows

import domain.automation.agents.{AgentDefinition, AgentRole, Checkpoint, RunProgram, RunService, RunSteps}
import domain.automation.models.ModelStep
import domain.automation.subjects.Approval
import domain.automation.workflows.WorkflowDefinition
import domain.kernel.creator.Creator
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.research.articles.{Article, Slug}
import kernel.Newtype
import util.jobs.RunJobs

import io.github.iltotore.iron.constraint.any.Pure

import java.time.Duration

import scala.caps.SharedCapability

final class InferFilter(owner: InferFilter.Owner, planner: InferFilter.Planner, codecs: InferFilter.Codecs)
    extends RunProgram:
  def pipeline: RunJobs.Pipeline = RunJobs.Pipeline.lift.carried(InferFilter.definition.id)
  def version: RunJobs.Version = RunJobs.Version.lift.carried(InferFilter.definition.version)

  def run(record: RunService.Record, steps: RunSteps, models: RunProgram.Models^)(using
      Creator
  ): Either[RunSteps.Halt, Unit] =
    for
      loaded <- steps.code(Checkpoint.Name("load"), codecs.loaded)(_ => owner.load(record))
      outcome <- loaded.recorded match
        case InferFilter.Recorded.Already =>
          Right(InferFilter.Outcome.already)
        case InferFilter.Recorded.Missing =>
          for
            inferred <- steps.restored(Checkpoint.Name("propose"), codecs.inferred)(
              planner.propose(record, loaded, models)
            )
            attribution <- steps
              .answered(
                Checkpoint.Name("propose"),
                AgentDefinition.FilterInferrer.name,
                Creator.Plugin("engine"),
                Creator.Workflow("infer-filter")
              )
              .left
              .map(RunSteps.Halt.Fail(_))
            proposed <- steps.code(Checkpoint.Name("record"), codecs.proposed) { writes =>
              owner.record(record, loaded, inferred, writes, steps.observations)(using attribution)
            }
          yield proposed.outcome
      _ <- steps.code(Checkpoint.Name("close"), codecs.closed) { writes =>
        owner.close(record, loaded, outcome, writes, steps.observations)
      }
    yield ()

object InferFilter:
  final case class Settings(
      limits: FilterInference.Limits,
      sample: FilterInference.Count,
      shown: FilterInference.Count,
      excerpt: FilterInference.Count,
      steps: ModelStep.Limits,
      limit: Duration
  )

  def definition: WorkflowDefinition = Definition()

  final private class Definition extends WorkflowDefinition:
    def id: WorkflowDefinition.Id = WorkflowDefinition.Id("infer-filter")
    def version: WorkflowDefinition.Version = WorkflowDefinition.Version(1)
    def target: WorkflowDefinition.Target = WorkflowDefinition.Target.Article
    def roles: Vector[AgentRole] = Vector(AgentRole.Planner)
    def definitions: Vector[AgentDefinition[?]] = Vector(AgentDefinition.FilterInferrer)
    def description: WorkflowDefinition.Description = WorkflowDefinition.Description(
      "propose the coverage filter of an article that records none (a model's answer, checked by code against the corpus and the article's citations); approving it records the filter"
    )

  enum Recorded derives CanEqual:
    case Already, Missing

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    def excerpt(body: Article.Body, chars: FilterInference.Count): Text =
      carry(unwrap(lift.carried(body)).take(FilterInference.Count.number(chars).max(0)))

  final case class Loaded(
      slug: Slug,
      title: Article.Title,
      kind: Article.Kind.Word,
      summary: Option[Article.Summary],
      tags: Vector[Article.Tag],
      recorded: Recorded,
      cited: Vector[Citekey],
      citedLines: Vector[Text],
      excerpt: Text,
      topics: Vector[Text],
      vocabulary: Vector[Text]
  ) derives CanEqual

  type Outcome = Outcome.T
  object Outcome extends Newtype[String, Pure]:
    def already: Outcome = Outcome("it records a filter already; nothing proposed")

  enum Applied derives CanEqual:
    case Recorded, Waiting, Nothing

  final case class Proposed(approval: Option[Approval.Id], applied: Applied, outcome: Outcome) derives CanEqual

  trait Planner extends SharedCapability:
    def propose(
        record: RunService.Record,
        loaded: Loaded,
        models: RunProgram.Models^
    ): Either[RunSteps.Halt, FilterInference.Inferred]

  trait Reach:
    def reach(
        record: RunService.Record,
        slug: Slug,
        filter: Article.Filter,
        cited: Vector[Citekey],
        sample: FilterInference.Count
    ): Either[Problems, FilterInference.Reach]

  trait Owner:
    def load(record: RunService.Record): Either[Problems, Loaded]
    def record(
        record: RunService.Record,
        loaded: Loaded,
        inferred: FilterInference.Inferred,
        writes: RunSteps.Writes,
        observations: RunSteps.Observations
    )(using Creator): Either[Problems, Proposed]
    def close(
        record: RunService.Record,
        loaded: Loaded,
        outcome: Outcome,
        writes: RunSteps.Writes,
        observations: RunSteps.Observations
    )(using Creator): Either[Problems, RunJobs.Progress]

  trait Codecs:
    def answer: RunSteps.Codec[FilterInference.Answer]
    def loaded: RunSteps.Codec[Loaded]
    def inferred: RunSteps.Codec[FilterInference.Inferred]
    def proposed: RunSteps.Codec[Proposed]
    def closed: RunSteps.Codec[RunJobs.Progress]

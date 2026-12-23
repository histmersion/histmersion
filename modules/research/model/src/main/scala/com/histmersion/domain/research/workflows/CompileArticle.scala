package com.histmersion
package domain.research.workflows

import domain.automation.agents.{AgentDefinition, AgentRole, Checkpoint, RunApprovals, RunProgram, RunService, RunSteps}
import domain.automation.approvals.ApprovalService
import domain.automation.models.{ModelStep, ToolLoop}
import domain.automation.subjects.AgentRun
import domain.automation.workflows.WorkflowDefinition
import domain.kernel.creator.Creator
import domain.kernel.problem.{Outcome, Problem, Problems}
import domain.library.Citekey
import domain.research.articles.{Article, Slug}
import kernel.Newtype
import util.jobs.RunJobs

import io.github.iltotore.iron.constraint.any.Pure

import java.time.Duration

import scala.annotation.tailrec
import scala.caps.SharedCapability

final class CompileArticle(
    owner: CompileArticle.Owner,
    writer: CompileArticle.Writer,
    codecs: CompileArticle.Codecs
) extends RunProgram:
  import CompileArticle.*

  def pipeline: RunJobs.Pipeline = RunJobs.Pipeline.lift.carried(definition.id)
  def version: RunJobs.Version = RunJobs.Version.lift.carried(definition.version)
  override def admitted(request: RunService.Request): Either[Problems, RunService.Request] =
    owner.admitted(request).map(_ => request)

  def run(record: RunService.Record, steps: RunSteps, models: RunProgram.Models^)(using
      Creator
  ): Either[RunSteps.Halt, Unit] =
    for
      snapshot <- steps.code(Step.snapshot, codecs.snapshot)(_ => owner.snapshot(record))
      found <- steps.code(Step.filter, codecs.found)(_ => owner.found(record, snapshot, steps.observations))
      _ <-
        if found.toExtract.isEmpty then
          steps.code(Step.close, codecs.closed) { writes =>
            owner.closed(record, Closing.Nothing(snapshot, found), writes, steps.observations)
          }
        else compile(record, steps, models, snapshot, found)
    yield ()

  private def compile(
      record: RunService.Record,
      steps: RunSteps,
      models: RunProgram.Models^,
      snapshot: Snapshot,
      found: Found
  )(using Creator): Either[RunSteps.Halt, RunJobs.Progress] =
    for
      extracted <- extractAll(record, steps, models, snapshot, found)
      evidence <- steps.code(Step.evidence, codecs.evidence)(_ => owner.evidence(record, found, extracted))
      closed <-
        if evidence.used.isEmpty then
          steps.code(Step.close, codecs.closed) { writes =>
            owner.closed(record, Closing.Unverified(snapshot, found), writes, steps.observations)
          }
        else
          for
            drafted <- steps.restored(Step.draft, codecs.drafted)(
              writer.draft(record, snapshot, found, evidence, extracted, models)
            )
            _ <- owner.warned(steps.observations, drafted.problems.map(Words.selfCheck)).left.map(RunSteps.Halt.Fail(_))
            attribution <- steps
              .answered(
                Step.draft,
                AgentDefinition.CompileWriter.name,
                Creator.Plugin("engine"),
                Creator.Workflow("compile-article")
              )
              .left
              .map(RunSteps.Halt.Fail(_))
            decided <- steps.approval(Step.approve, codecs.decided, owner.approval(record, drafted))(using attribution)
            written <- steps.code(Step.write, codecs.written) { writes =>
              owner.write(record, snapshot, drafted, decided, writes, steps.observations)(using attribution)
            }
            review <- steps.code(Step.review, codecs.review) { _ =>
              owner.review(record, snapshot, written, steps.observations)
            }
            line <- steps.code(Step.close, codecs.closed) { writes =>
              owner.closed(record, Closing.Drafted(drafted, written, review), writes, steps.observations)
            }
          yield line
    yield closed

  private def extractAll(
      record: RunService.Record,
      steps: RunSteps,
      models: RunProgram.Models^,
      snapshot: Snapshot,
      found: Found
  ): Either[RunSteps.Halt, Vector[CompileEvidence.Extracted]] =
    @tailrec
    def loop(
        rest: List[Citekey],
        index: CompileEvidence.Index,
        done: Vector[CompileEvidence.Extracted]
    ): Either[RunSteps.Halt, Vector[CompileEvidence.Extracted]] = rest match
      case Nil             => Right(done)
      case citekey :: tail =>
        val one = steps
          .restored(Step.extract(index), codecs.extracted)(
            writer.extract(record, snapshot, found, citekey, index, models)
          )
          .flatMap(extracted =>
            owner.warned(steps.observations, extracted.dropped).left.map(RunSteps.Halt.Fail(_)).map(_ => extracted)
          )
        one match
          case Left(halt)       => Left(halt)
          case Right(extracted) => loop(tail, index.next, done :+ extracted)
    loop(found.toExtract.toList, CompileEvidence.Index.first, Vector.empty)

object CompileArticle:
  final case class Settings(
      maxSources: CompileEvidence.Count,
      recordChars: CompileEvidence.Count,
      maxClaims: CompileEvidence.Count,
      draftMaxTokens: ToolLoop.MaxTokens,
      review: Review,
      minRatio: ReviewPanel.MinRatio,
      reasonChars: ReviewPanel.Count,
      steps: ModelStep.Limits,
      limit: Duration
  )

  enum Review derives CanEqual:
    case Chained, Unchained

  def definition: WorkflowDefinition = Definition()

  final private class Definition extends WorkflowDefinition:
    def id: WorkflowDefinition.Id = WorkflowDefinition.Id("compile-article")
    def version: WorkflowDefinition.Version = WorkflowDefinition.Version(2)
    def target: WorkflowDefinition.Target = WorkflowDefinition.Target.Article
    override def presence: WorkflowDefinition.Presence = WorkflowDefinition.Presence.Optional
    def roles: Vector[AgentRole] = Vector(AgentRole.Extractor, AgentRole.Writer)
    def definitions: Vector[AgentDefinition[?]] =
      Vector(AgentDefinition.CompileExtractor, AgentDefinition.CompileWriter)
    def description: WorkflowDefinition.Description = WorkflowDefinition.Description(
      "compile a new article, or a section to append to an existing one, from the sources a filter returns: verified claim table, evidence model, draft, code self-check, then a person approves before anything is written, and a review-article run with fix follows"
    )

  object Step:
    def snapshot: Checkpoint.Name = Checkpoint.Name("snapshot")
    def filter: Checkpoint.Name = Checkpoint.Name("filter")
    def extract(index: CompileEvidence.Index): Checkpoint.Name =
      Checkpoint.Name.lift.carried(Words.extract(index))
    def evidence: Checkpoint.Name = Checkpoint.Name("evidence")
    def draft: Checkpoint.Name = Checkpoint.Name("draft")
    def approve: Checkpoint.Name = Checkpoint.Name("approve")
    def write: Checkpoint.Name = Checkpoint.Name("write")
    def review: Checkpoint.Name = Checkpoint.Name("review")
    def close: Checkpoint.Name = Checkpoint.Name("close")

  final case class Snapshot(
      slug: Slug,
      mode: CompileDraft.Mode,
      title: Article.Title,
      kind: Article.Kind.Word,
      body: Article.Body,
      updatedAt: Option[Article.Time],
      filter: Option[Article.Filter],
      tags: Vector[Article.Tag],
      reasons: Vector[CompileDraft.Reason]
  ) derives CanEqual

  final case class Found(
      filter: CompileEvidence.Line,
      total: CompileEvidence.Count,
      sources: Vector[CompileEvidence.Fact],
      toExtract: Vector[Citekey]
  ) derives CanEqual

  enum Wrote derives CanEqual:
    case Written, Unwritten

  type Why = Why.T
  object Why extends Newtype[String, Pure]

  final case class Written(written: Wrote, why: Why, previousVersion: Option[Article.Version.Id]) derives CanEqual

  enum Closing derives CanEqual:
    case Nothing(snapshot: Snapshot, found: Found)
    case Unverified(snapshot: Snapshot, found: Found)
    case Drafted(drafted: CompileDraft.Drafted, written: Written, review: Option[AgentRun.Id])

  enum Refused extends Problem derives CanEqual:
    case Untitled(slug: Slug)
    case Unfiltered(slug: Slug)

    def outcome: Outcome = this match
      case Untitled(_) | Unfiltered(_) => Outcome.Usage

  trait Writer extends SharedCapability:
    def extract(
        record: RunService.Record,
        snapshot: Snapshot,
        found: Found,
        citekey: Citekey,
        index: CompileEvidence.Index,
        models: RunProgram.Models^
    ): Either[RunSteps.Halt, CompileEvidence.Extracted]
    def draft(
        record: RunService.Record,
        snapshot: Snapshot,
        found: Found,
        evidence: CompileEvidence.Evidence,
        extracted: Vector[CompileEvidence.Extracted],
        models: RunProgram.Models^
    ): Either[RunSteps.Halt, CompileDraft.Drafted]

  trait Owner:
    def admitted(request: RunService.Request): Either[Problems, Unit]
    def snapshot(record: RunService.Record): Either[Problems, Snapshot]
    def found(
        record: RunService.Record,
        snapshot: Snapshot,
        observations: RunSteps.Observations
    ): Either[Problems, Found]
    def evidence(
        record: RunService.Record,
        found: Found,
        extracted: Vector[CompileEvidence.Extracted]
    ): Either[Problems, CompileEvidence.Evidence]
    def warned(observations: RunSteps.Observations, lines: Vector[CompileEvidence.Text]): Either[Problems, Unit]
    def approval(record: RunService.Record, drafted: CompileDraft.Drafted): ApprovalService.Proposed
    def write(
        record: RunService.Record,
        snapshot: Snapshot,
        drafted: CompileDraft.Drafted,
        decided: RunApprovals.Decided,
        writes: RunSteps.Writes,
        observations: RunSteps.Observations
    )(using Creator): Either[Problems, Written]
    def review(
        record: RunService.Record,
        snapshot: Snapshot,
        written: Written,
        observations: RunSteps.Observations
    )(using Creator): Either[Problems, Option[AgentRun.Id]]
    def closed(
        record: RunService.Record,
        closing: Closing,
        writes: RunSteps.Writes,
        observations: RunSteps.Observations
    )(using Creator): Either[Problems, RunJobs.Progress]

  trait Children:
    def started(parent: RunService.Record, child: RunService.Request)(using
        Creator
    ): Either[Problems, RunService.Record]

  trait Codecs:
    def snapshot: RunSteps.Codec[Snapshot]
    def found: RunSteps.Codec[Found]
    def extracted: RunSteps.Codec[CompileEvidence.Extracted]
    def evidence: RunSteps.Codec[CompileEvidence.Evidence]
    def drafted: RunSteps.Codec[CompileDraft.Drafted]
    def decided: RunSteps.Codec[RunApprovals.Decided]
    def written: RunSteps.Codec[Written]
    def review: RunSteps.Codec[Option[AgentRun.Id]]
    def closed: RunSteps.Codec[RunJobs.Progress]

  private object Words extends Newtype[String, Pure]:
    private[CompileArticle] def extract(index: CompileEvidence.Index): T =
      carry(s"extract-${CompileEvidence.Index.number(index)}")
    private[CompileArticle] def selfCheck(problem: CompileDraft.Text): CompileEvidence.Text =
      CompileEvidence.Text.lift.carried(carry(s"self-check: ${unwrap(lift.carried(problem))}"))

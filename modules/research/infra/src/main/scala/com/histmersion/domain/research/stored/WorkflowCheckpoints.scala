package com.histmersion
package domain.research.stored

import domain.automation.agents.{Checkpoint, RunSteps}
import domain.automation.subjects.Approval
import domain.library.Citekey
import domain.research.articles.{Article, Slug}
import domain.research.workflows.{FilterInference, InferFilter}
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import util.jobs.RunJobs

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException, JsonValueCodec}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

private[research] object WorkflowCheckpoints:
  def inferFilter: InferFilter.Codecs = InferFilterCodecs()

  final private class InferFilterCodecs extends InferFilter.Codecs:
    def answer: RunSteps.Codec[FilterInference.Answer] = codec[Answer, FilterInference.Answer](
      _.transformInto[FilterInference.Answer],
      _.transformInto[Answer]
    )
    def loaded: RunSteps.Codec[InferFilter.Loaded] = codec[Loaded, InferFilter.Loaded](
      _.transformInto[InferFilter.Loaded],
      _.transformInto[Loaded]
    )
    def inferred: RunSteps.Codec[FilterInference.Inferred] = codec[Inferred, FilterInference.Inferred](
      _.transformInto[FilterInference.Inferred],
      _.transformInto[Inferred]
    )
    def proposed: RunSteps.Codec[InferFilter.Proposed] = codec[Proposed, InferFilter.Proposed](
      _.transformInto[InferFilter.Proposed],
      _.transformInto[Proposed]
    )
    def closed: RunSteps.Codec[RunJobs.Progress] = codec[RunJobs.Progress, RunJobs.Progress](identity, identity)

  final private case class Answer(
      rationale: FilterInference.Rationale,
      query: Option[Article.Filter.Query],
      topics: Vector[Article.Filter.Topic],
      tags: Vector[Article.Tag],
      extraQueries: Vector[Article.Filter.Query]
  ) derives KindlingsJsonValueCodec

  final private case class Loaded(
      slug: Slug,
      title: Article.Title,
      kind: Article.Kind.Word,
      summary: Option[Article.Summary],
      tags: Vector[Article.Tag],
      recorded: InferFilter.Recorded,
      cited: Vector[Citekey],
      citedLines: Vector[InferFilter.Text],
      excerpt: InferFilter.Text,
      topics: Vector[InferFilter.Text],
      vocabulary: Vector[InferFilter.Text]
  ) derives KindlingsJsonValueCodec

  final private case class Proposal(
      slug: Slug,
      filter: CoverageStored,
      rationale: FilterInference.Rationale,
      total: FilterInference.Count,
      cited: FilterInference.Count,
      citedIn: FilterInference.Count,
      missed: Vector[Citekey],
      sample: Vector[Citekey]
  ) derives KindlingsJsonValueCodec

  final private case class Inferred(proposal: Option[Proposal], reasons: Vector[FilterInference.Reason])
      derives KindlingsJsonValueCodec

  final private case class Proposed(
      approval: Option[Approval.Id],
      applied: InferFilter.Applied,
      outcome: InferFilter.Outcome
  ) derives KindlingsJsonValueCodec

  private def codec[S, A](decoded: S -> A, encoded: A -> S)(using JsonValueCodec[S]): RunSteps.Codec[A] =
    new RunSteps.Codec[A]:
      def read(output: Checkpoint.Output): Either[RunSteps.Feedback, A] =
        try
          readFromString[Option[S]](Text.raw(output))(using summon[KindlingsJsonValueCodec[Option[S]]])
            .toRight(RunSteps.Feedback("the checkpoint is not the step's stored shape"))
            .map(decoded)
        catch case _: JsonReaderException => Left(RunSteps.Feedback("the checkpoint is not the step's stored shape"))
      def write(value: A): Checkpoint.Output = Text.output(writeToString(encoded(value)))

  private object Text extends Newtype[String, Pure]:
    def raw(output: Checkpoint.Output): String = unwrap(lift.carried(output))
    def output(document: String): Checkpoint.Output = Checkpoint.Output.lift.carried(carry(document))

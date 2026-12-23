package com.histmersion
package domain.research.workflows

import api.research.workflows.FilterAnswer
import domain.automation.agents.{
  AgentDefinition,
  AgentRole,
  Checkpoint,
  RunProgram,
  RunSelection,
  RunService,
  RunSteps,
  StepState
}
import domain.automation.agents.generation.{Canonical, Definition, ToolStyle}
import domain.automation.models.{Answer, Message, ModelRef, ToolLoop}
import domain.research.articles.Article
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.registry.ToolInput
import util.nonempty.NonEmptyVector
import util.runtime.Live

import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.Transformer
import io.scalaland.chimney.dsl.*

import scala.caps.SharedCapability

final class FilterInferrer(
    reach: InferFilter.Reach,
    canonical: Canonical.Source,
    answer: Answer[FilterInference.Answer],
    codecs: InferFilter.Codecs,
    settings: Live[InferFilter.Settings],
    selection: FilterInferrer.Selection
) extends InferFilter.Planner:
  def propose(
      record: RunService.Record,
      loaded: InferFilter.Loaded,
      models: RunProgram.Models^
  ): Either[RunSteps.Halt, FilterInference.Inferred] =
    for
      model <- selection.forRun(record, AgentRole.Planner)
      current <- canonical.read.left.map(RunSteps.Halt.Fail(_))
      definition <- current.definitions
        .find(_.name == AgentDefinition.FilterInferrer.name)
        .toRight(
          RunSteps.Halt.Fail(
            NonEmptyVector
              .one(Definition.Refused(Definition.File("agents/filter-inferrer.md"), Definition.Flaw.Unreadable))
          )
        )
      system <- current.system(definition, ToolStyle.Bare).left.map(RunSteps.Halt.Fail(_))
      config = settings.current
      inferred <- models.checked(
        AgentDefinition.FilterInferrer,
        Checkpoint.Name("propose"),
        model,
        ToolLoop.Step(
          system = ToolLoop.System.lift.carried(system),
          prompt = FilterInferrer.Text.input(loaded, config.limits),
          tools = Vector.empty,
          answer = answer,
          maxIterations = ToolLoop.Iteration.lift.carried(definition.maxTurns),
          maxTokens = config.steps.maxTokens
        ),
        raw = codecs.answer,
        codec = codecs.inferred,
        retries = StepState.MaxRetries.lift.carried(config.steps.retries),
        limit = config.limit,
        allowed = AgentDefinition.FilterInferrer.tools
      )((answered, round) =>
        FilterInference.answered(loaded.slug, answered, loaded.cited, config.limits, round)(filter =>
          reach
            .reach(record, loaded.slug, filter, loaded.cited, config.sample)
            .left
            .map(_ => Vector(FilterInference.unmeasured))
        )
      )
    yield inferred

object FilterInferrer:
  private given Transformer[FilterAnswer.Text, FilterInference.Rationale] = FilterInference.Rationale.lift.carried(_)
  private given Transformer[FilterAnswer.Text, Article.Filter.Query] = Article.Filter.Query.lift.carried(_)
  private given Transformer[FilterAnswer.Text, Article.Filter.Topic] = Article.Filter.Topic.lift.carried(_)
  private given Transformer[FilterAnswer.Text, Article.Tag] = Article.Tag.lift.carried(_)

  def shape: Answer.Shape =
    Answer.Shape(Answer.Schema.lift.carried(ToolInput.named(summon[KindlingsSchema[FilterAnswer]].schema)), None)

  def answer(wire: Answer[FilterAnswer]): Answer[FilterInference.Answer] = new Answer[FilterInference.Answer]:
    def shape: Answer.Shape = wire.shape
    def decode(text: Message.Text): Either[Answer.Decoding, FilterInference.Answer] =
      wire.decode(text).map(_.transformInto[FilterInference.Answer])

  trait Selection extends SharedCapability:
    def forRun(record: RunService.Record, role: AgentRole): Either[RunSteps.Halt, ModelRef]

  object Selection:
    def apply(selection: RunSelection): Selection = new Selection:
      def forRun(record: RunService.Record, role: AgentRole): Either[RunSteps.Halt, ModelRef] =
        selection.forRun(record, role).map(_.model)

  private object Text extends Newtype[String, Pure]:
    def input(loaded: InferFilter.Loaded, limits: FilterInference.Limits): Message.Text =
      val shown = loaded.citedLines.size
      val cited =
        if shown == 0 then "none"
        else
          loaded.citedLines.map(line => s"- ${line.shown}").mkString("\n", "\n", "") +
            (if loaded.cited.size > shown then s"\n- … and ${loaded.cited.size - shown} more" else "")
      val article =
        s"slug: ${loaded.slug.shown}\ntitle: ${loaded.title.shown}\nkind: ${loaded.kind.shown}\n" +
          s"summary: ${loaded.summary.fold("none")(_.shown)}\ntags: ${loaded.tags.map(_.shown).mkString(", ")}"
      Message.Text.lift.carried(
        carry(
          s"Infer the filter this article is compiled from.\n\n${data(tag = "article", body = article)}\n\n" +
            s"${data(tag = "article-text", body = loaded.excerpt.shown)}\n\nThe sources it cites (${loaded.cited.size}): $cited\n\n" +
            s"The corpus's most used topics: ${loaded.topics.map(_.shown).mkString(", ")}\n" +
            s"Its most used tags: ${loaded.vocabulary.map(_.shown).mkString(", ")}\n\n" +
            s"Limits: the filter returns at least ${limits.minHits.shown} and at most ${limits.maxHits.shown} sources, " +
            s"and at least ${limits.minCitedShare.shown} (as a share of one) of the sources the article cites."
        )
      )
    private def data(tag: String, body: String): String =
      s"<$tag>\n" + body.replace(s"</$tag>", s"</ $tag>") + s"\n</$tag>"

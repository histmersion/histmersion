package com.histmersion
package domain.research.agents

import api.kernel.Markdown
import api.research.agents.ResearchToolInput
import api.research.articles.{Article as WireArticle, ArticleOperations, Draft as WireDraft}
import domain.automation.agents.{AgentTool, ToolResultCap}
import domain.automation.agents.AgentTool.Contribution
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.research.articles.{CoverageControllers, DraftControllers, GetControllers}
import kernel.boundary.text.Show.shown
import operations.registry.ToolInput
import util.nonempty.NonEmptyVector
import util.runtime.Live

import com.github.plokhotnyuk.jsoniter_scala.core.JsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema

final class ResearchAgentTools(
    get: GetControllers,
    drafts: DraftControllers,
    coverage: CoverageControllers,
    caps: Live[ToolResultCap]
):
  import ResearchAgentTools.*

  val article: Contribution^{} = new Read[AgentTool.GetArticle, ResearchToolInput.GetArticle](
    Contribution.Description(
      "One compiled article by slug: body, summary, the generated coverage sections, the sources it cites (title, year, status), backlinks. `parts` = comma-separated body,summary,coverage,cited,backlinks."
    ),
    caps,
    ToolResultCap.Hint("ask for fewer `parts`")
  ):
    def answered(asked: ResearchToolInput.GetArticle): Either[Problems, Markdown] =
      val input = (asked.slug, WireArticle.Brief(literal = false), asked.parts)
      get.get(input._1, input._2).map(ArticleOperations.markdown(ArticleOperations.GetArticle, input, _))

  val checkEdits: Contribution^{} = new Read[AgentTool.CheckEdits, ResearchToolInput.CheckEdits](
    Contribution.Description(
      "Dry-run edits (or a whole draft `body`) against the stored article: which edits apply, and what the review checks find in the result. Nothing is written."
    ),
    caps,
    ToolResultCap.Hint("dry-run fewer edits at once")
  ):
    def answered(asked: ResearchToolInput.CheckEdits): Either[Problems, Markdown] =
      edits(asked.edits.getOrElse(Vector.empty)).flatMap { parsed =>
        val check = WireDraft.Asked.Check(
          edits = Option.when(parsed.nonEmpty)(parsed),
          body = asked.body,
          kind = asked.kind
        )
        val input = (asked.slug, check)
        drafts.check(input._1, input._2).map(ArticleOperations.markdown(ArticleOperations.CheckDraft, input, _))
      }

  val articleCoverage: Contribution^{} = new Read[AgentTool.ArticleCoverage, ResearchToolInput.ArticleCoverage](
    Contribution.Description(
      "An article's recorded filter: its sources, which are cited, each other one's stored reason, the drift (sources with no reason), and the generated Not used list and Method note."
    ),
    caps,
    ToolResultCap.Hint("read one source's record with get_source")
  ):
    def answered(asked: ResearchToolInput.ArticleCoverage): Either[Problems, Markdown] =
      coverage.coverage(asked.slug).map(ArticleOperations.markdown(ArticleOperations.CoverageOf, asked.slug, _))

object ResearchAgentTools:
  enum Problem extends KernelProblem derives CanEqual:
    case UnknownOp(op: ResearchToolInput.Op)

    def outcome: Outcome = Outcome.Usage

  private def edits(asked: Vector[ResearchToolInput.EditAnswer]): Either[Problems, Vector[WireDraft.Asked.Edit]] =
    asked.foldLeft[Either[Problems, Vector[WireDraft.Asked.Edit]]](Right(Vector.empty))((parsed, edit) =>
      parsed.flatMap(done =>
        ToolInput
          .word[WireDraft.Op](edit.op.shown)
          .map(op => done :+ WireDraft.Asked.Edit(op, edit.anchor, edit.text))
          .toRight(NonEmptyVector.one(Problem.UnknownOp(edit.op)))
      )
    )

  abstract private class Read[T <: AgentTool, A](
      val description: Contribution.Description,
      caps: Live[ToolResultCap],
      hint: ToolResultCap.Hint
  )(using
      AgentTool.Named[T],
      JsonValueCodec[A],
      KindlingsSchema[A]
  ) extends Contribution.Of[T]:
    def answered(asked: A): Either[Problems, Markdown]

    final def inputSchema: Contribution.Schema =
      Contribution.Schema.lift.carried(ToolInput.of(summon[KindlingsSchema[A]].schema))

    final def reads: Set[Contribution.Read] = Set(Contribution.Read.Library, Contribution.Read.Research)

    final def call(arguments: Contribution.Arguments)(using
        AgentTool.Grant[T]
    ): Either[Problems, Contribution.Answer] =
      ToolInput
        .read[A](arguments.shown)
        .flatMap(answered)
        .map(text => caps.current.capped(Contribution.Answer.lift.carried(text), hint))

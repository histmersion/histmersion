package com.histmersion
package domain.research.workflows

import api.research.workflows.ArticlesAnswer
import domain.automation.agents.{AgentDefinition, AgentRole, RunOptions, RunProgram, RunService, RunSteps, StepState}
import domain.automation.agents.generation.{Canonical, Definition, ToolStyle}
import domain.automation.models.{Answer, Message, ToolLoop}
import domain.automation.subjects.Proposal
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.search.{Search, SearchService}
import domain.research.articles.{Article, ArticleService, Coverage, PutControllers, Slug}
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import util.nonempty.NonEmptyVector
import util.runtime.Live

import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.Transformer
import io.scalaland.chimney.dsl.*

final class AreaPlanner(
    canonical: Canonical.Source,
    answer: Answer[ArticlesAnswer.Plan],
    raw: RunSteps.Codec[ArticlesAnswer.Plan],
    codecs: ProposeArticles.Codecs,
    settings: Live[ProposeArticles.Settings],
    selection: FilterInferrer.Selection,
    options: RunOptions.Reader,
    site: AreaPlanner.Site
) extends ProposeArticles.Planner:
  import AreaPlanner.*

  def propose(
      record: RunService.Record,
      loaded: ProposeArticles.Loaded,
      models: RunProgram.Models^
  ): Either[RunSteps.Halt, Proposal.Planned] =
    val config = settings.current
    val read = options.read(record.row.params).toOption
    val limits = AreaPlanner.limits(config, read)
    val reaching = site.reaching(record, config.overlapSources)
    val existing = loaded.articles.map(article =>
      (article.slug, article.filter.fold(Set.empty[Citekey])(reaching(_).sources) ++ article.cited)
    )
    val taken = loaded.articles.map(_.slug).toSet
    for
      model <- selection.forRun(record, AgentRole.Planner)
      current <- canonical.read.left.map(RunSteps.Halt.Fail(_))
      found <- current.definitions
        .find(_.name == AgentDefinition.ArticlePlanner.name)
        .toRight(
          RunSteps.Halt.Fail(
            NonEmptyVector.one(
              Definition.Refused(ReviewPanelist.Words.file(AgentDefinition.ArticlePlanner), Definition.Flaw.Unreadable)
            )
          )
        )
      system <- current.system(found, ToolStyle.Bare).left.map(RunSteps.Halt.Fail(_))
      plan <- models.checked(
        AgentDefinition.ArticlePlanner,
        ProposeArticles.Step.propose,
        model,
        ToolLoop.Step(
          system = ToolLoop.System.lift.carried(system),
          prompt = Words.message(Words.input(loaded, limits, read.fold(Vector.empty[RunOptions.Text])(_.notes))),
          tools = Vector.empty,
          answer = answer,
          maxIterations = ToolLoop.Iteration.lift.carried(found.maxTurns),
          maxTokens = config.steps.maxTokens
        ),
        raw = raw,
        codec = codecs.plan,
        retries = StepState.MaxRetries.lift.carried(config.steps.retries),
        limit = config.limit,
        allowed = AgentDefinition.ArticlePlanner.tools
      ) { (said, round) =>
        ArticlePlanning.planned(
          said.transformInto[ArticlePlanning.Answer],
          loaded.slug,
          limits,
          round,
          ArticlePlanning.Corpus(slug => !taken(slug) && site.free(record, slug), reaching, existing)
        )
      }
    yield plan

object AreaPlanner:
  final case class Site(articles: ArticleService, search: SearchService, authorizer: Authorizer):
    private[workflows] def free(record: RunService.Record, slug: Slug): Boolean =
      reading(record)(articles.canonical(slug).flatMap(articles.load)).fold(_ => false, _.isEmpty)

    def reaching(record: RunService.Record, most: ArticlePlanning.Count): Article.Filter -> ArticlePlanning.Reach =
      filter =>
        reading(record) {
          for
            asked <- Coverage.selecting(Slug("planned"), filter)
            first <- Search.Selection.Most.lift.parsed(most).left.map(PutControllers.refused)
            found <- search.selection(asked, first)
          yield ArticlePlanning.Reach(
            ArticlePlanning.Count.lift.carried(found.total),
            found.sources.map(_.citekey).toSet
          )
        }.getOrElse(ArticlePlanning.Reach(ArticlePlanning.Count(0), Set.empty))

    private def reading[A](record: RunService.Record)(work: => Either[Problems, A]): Either[Problems, A] =
      authorizer.lend(Grant.LibraryRead, record.row.starter.getOrElse(Principal.Anonymous))(work).flatten

  def limits(settings: ProposeArticles.Settings, read: Option[RunOptions]): ArticlePlanning.Limits =
    ArticlePlanning.Limits.bounded(
      minSources = read
        .flatMap(_.minSources)
        .map(ArticlePlanning.Count.lift.carried(_))
        .getOrElse(settings.minSources),
      maxOverlap = settings.maxOverlap,
      maxArticles = read
        .flatMap(_.maxArticles)
        .map(ArticlePlanning.Count.lift.carried(_))
        .getOrElse(settings.maxArticles)
    )

  given Transformer[ArticlesAnswer.Text, ArticlePlanning.Text] = ArticlePlanning.Text.lift.carried(_)

  private object Words extends Newtype[String, Pure]:
    private[AreaPlanner] def message(text: String): Message.Text = Message.Text.lift.carried(carry(text))

    private def data(tag: String, body: String): String =
      s"<$tag>\n" + body.replace(s"</$tag>", s"</ $tag>") + s"\n</$tag>"

    private def listed(items: Vector[String]): String =
      if items.isEmpty then "none" else items.map(item => s"- $item").mkString("\n", "\n", "")

    private def line(filter: Article.Filter): String =
      Vector(
        filter.query.map(query => s"\"${query.shown}\""),
        Option.when(filter.topics.nonEmpty)(s"topics ${filter.topics.map(_.shown).mkString(", ")}"),
        Option.when(filter.tags.nonEmpty)(s"tags ${filter.tags.map(_.shown).mkString(", ")}")
      ).flatten.mkString(" · ")

    private[AreaPlanner] def input(
        loaded: ProposeArticles.Loaded,
        limits: ArticlePlanning.Limits,
        notes: Vector[RunOptions.Text]
    ): String =
      val period = (loaded.periodStart, loaded.periodEnd) match
        case (Some(start), Some(end)) => s"${start.shown} to ${end.shown} (signed years, BCE negative)"
        case _                        => "not given"
      val area =
        s"slug: ${loaded.slug.shown}\ntitle: ${loaded.title.shown}\nnotes: ${loaded.notes.fold("none")(_.shown)}\n" +
          s"tags: ${loaded.tags.map(_.shown).mkString(", ")}\nregions: ${loaded.regions.map(_.shown).mkString(", ")}\n" +
          s"period: $period"
      val articles = loaded.articles.map(article =>
        s"[[${article.slug.shown}]] — ${article.title.shown}" + article.filter.fold(" (no filter)")(f =>
          s" · ${line(f)}"
        )
      )
      val noted =
        if notes.isEmpty then ""
        else "\n\nNotes from the person who started this run:\n" + notes.map(note => s"- ${note.shown}").mkString("\n")
      s"Plan the articles of this research area.\n\n${data(tag = "research-area", body = area)}\n\n" +
        s"Its articles, its parent's and its sub-areas' (and the ones already planned): ${listed(articles)}\n\n" +
        s"Its search queries: ${listed(loaded.queries.map(_.shown))}\n\n" +
        s"The corpus's most used topics: ${loaded.topics.map(_.shown).mkString(", ")}\n" +
        s"Its most used tags: ${loaded.vocabulary.map(_.shown).mkString(", ")}\n\n" +
        s"Limits: at most ${ArticlePlanning.Count.number(limits.maxArticles)} articles; each filter returns at least " +
        s"${ArticlePlanning.Count.number(limits.minSources)} sources, and less than " +
        s"${(ArticlePlanning.Share.fraction(limits.maxOverlap) * 100).round}% of them may belong to an article the area " +
        "already has." + noted

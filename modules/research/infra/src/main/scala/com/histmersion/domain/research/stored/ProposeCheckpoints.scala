package com.histmersion
package domain.research.stored

import domain.automation.agents.{Checkpoint, RunSteps}
import domain.automation.goals.StoredGoal
import domain.automation.subjects.{Approval, Goal, OpenWork, Proposal, Subject}
import domain.kernel.time.Year
import domain.library.Citekey
import domain.research.articles.{Article, Slug}
import domain.research.workflows.{ArticlePlanning, ProposeArticles}
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import util.jobs.RunJobs

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException, JsonValueCodec}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec.given
import io.github.iltotore.iron.constraint.any.Pure

private[research] object ProposeCheckpoints:
  def codecs: ProposeArticles.Codecs = Codecs()

  final private class Codecs extends ProposeArticles.Codecs:
    def loaded: RunSteps.Codec[ProposeArticles.Loaded] =
      codec[LoadedRow, ProposeArticles.Loaded](row => Some(row.loaded), LoadedRow.of)
    def plan: RunSteps.Codec[Proposal.Planned] = codec[PlanRow, Proposal.Planned](_.planned, PlanRow.of)
    def recorded: RunSteps.Codec[ProposeArticles.Recorded] =
      codec[RecordedRow, ProposeArticles.Recorded](
        row => Some(ProposeArticles.Recorded(row.approval, row.line)),
        recorded => RecordedRow(recorded.approval, recorded.line)
      )
    def closed: RunSteps.Codec[RunJobs.Progress] = codec[RunJobs.Progress, RunJobs.Progress](Some(_), identity)

  final case class ExistingRow(
      slug: Slug,
      title: Article.Title,
      filter: Option[CoverageStored],
      cited: Option[Vector[Citekey]]
  ) derives KindlingsJsonValueCodec

  final case class LoadedRow(
      slug: Goal.Slug,
      title: Goal.Title,
      notes: Option[StoredGoal.Notes],
      tags: Vector[StoredGoal.Tag],
      regions: Vector[StoredGoal.Region],
      periodStart: Option[Year],
      periodEnd: Option[Year],
      articles: Vector[ExistingRow],
      queries: Vector[OpenWork.Text],
      topics: Vector[OpenWork.Text],
      tags0: Vector[OpenWork.Text]
  ) derives KindlingsJsonValueCodec:
    def loaded: ProposeArticles.Loaded =
      ProposeArticles.Loaded(
        slug = slug,
        title = title,
        notes = notes,
        tags = tags,
        regions = regions,
        periodStart = periodStart,
        periodEnd = periodEnd,
        articles = articles.map(row =>
          ArticlePlanning.Existing(row.slug, row.title, row.filter.map(_.filter), row.cited.getOrElse(Vector.empty))
        ),
        queries = queries,
        topics = topics,
        vocabulary = tags0
      )

  object LoadedRow:
    def of(loaded: ProposeArticles.Loaded): LoadedRow =
      LoadedRow(
        slug = loaded.slug,
        title = loaded.title,
        notes = loaded.notes,
        tags = loaded.tags,
        regions = loaded.regions,
        periodStart = loaded.periodStart,
        periodEnd = loaded.periodEnd,
        articles = loaded.articles.map(existing =>
          ExistingRow(existing.slug, existing.title, existing.filter.map(stored), Some(existing.cited))
        ),
        queries = loaded.queries,
        topics = loaded.topics,
        tags0 = loaded.vocabulary
      )

  final case class ArticleRow(
      slug: Subject,
      title: OpenWork.Text,
      kind: OpenWork.Text,
      filter: CoverageStored,
      why: OpenWork.Text,
      hits: OpenWork.Number,
      overlap: Proposal.Ratio,
      overlapWith: Option[Subject]
  ) derives KindlingsJsonValueCodec

  final case class PlanRow(
      goal: Subject,
      rationale: OpenWork.Text,
      articles: Vector[ArticleRow],
      dropped: Vector[Json]
  ) derives KindlingsJsonValueCodec:
    def planned: Option[Proposal.Planned] =
      val issues = dropped.map(Dropped.issue)
      Option.when(issues.forall(_.isDefined))(
        Proposal.Planned(
          goal = goal,
          rationale = rationale,
          articles = articles.map(row =>
            Proposal.Article(
              slug = row.slug,
              title = row.title,
              kind = row.kind,
              filter = ArticlePlanning.selection(row.filter.filter),
              why = row.why,
              hits = row.hits,
              overlap = row.overlap,
              overlapWith = row.overlapWith
            )
          ),
          dropped = issues.flatten
        )
      )

  object PlanRow:
    def of(plan: Proposal.Planned): PlanRow =
      PlanRow(
        goal = plan.goal,
        rationale = plan.rationale,
        articles = plan.articles.map(article =>
          ArticleRow(
            slug = article.slug,
            title = article.title,
            kind = article.kind,
            filter = stored(ArticlePlanning.filter(article.filter)),
            why = article.why,
            hits = article.hits,
            overlap = article.overlap,
            overlapWith = article.overlapWith
          )
        ),
        dropped = plan.dropped.map(Dropped.json)
      )

  final case class RecordedRow(approval: Option[Approval.Id], line: ProposeArticles.Line)
      derives KindlingsJsonValueCodec

  private def stored(filter: Article.Filter): CoverageStored =
    CoverageStored(
      filter.query,
      filter.topics,
      filter.tags,
      filter.status,
      filter.places,
      filter.authors,
      from = filter.from,
      to = filter.to,
      extraQueries = filter.extraQueries
    )

  private object Dropped extends Newtype[String, Pure]:
    private def text(value: String): OpenWork.Text = OpenWork.Text.lift.carried(carry(value))
    private def raw(value: OpenWork.Text): String = unwrap(lift.carried(value))

    def issue(json: Json): Option[OpenWork.Issue] = json match
      case Json.Str(said) =>
        Some(
          OpenWork.Issue(group = text("Content"), kind = text("Text"), text = text(said), actor = OpenWork.Actor.Owner)
        )
      case Json.Obj(fields) =>
        val read = fields.fields.toMap
        def field(name: String): Option[String] = read.get(name).collect { case Json.Str(value) => value }
        val cause = read.get("data").collect { case Json.Obj(data) => data.fields.toMap.get("cause") }.flatten
        for
          group <- field("group")
          kind <- field("case")
          said <- field("text")
        yield OpenWork.Issue(
          group = text(group),
          kind = text(kind),
          text = text(said),
          actor = if cause.contains(Json.Str("plan-quota")) then OpenWork.Actor.Agents else OpenWork.Actor.Owner
        )
      case _ => None

    def json(issue: OpenWork.Issue): Json =
      Json.Obj(
        JsonObject(
          Vector(
            "group" -> Json.Str(raw(issue.group)),
            "case" -> Json.Str(raw(issue.kind)),
            "text" -> Json.Str(raw(issue.text)),
            "data" -> (issue.actor match
              case OpenWork.Actor.Agents => Json.Obj(JsonObject(Vector("cause" -> Json.Str("plan-quota"))))
              case OpenWork.Actor.Owner  => Json.Null)
          )
        )
      )

  private def codec[S, A](decoded: S -> Option[A], encoded: A -> S)(using JsonValueCodec[S]): RunSteps.Codec[A] =
    new RunSteps.Codec[A]:
      def read(output: Checkpoint.Output): Either[RunSteps.Feedback, A] =
        try
          Option(readFromString[S](Words.raw(output)))
            .flatMap(decoded)
            .toRight(RunSteps.Feedback("the checkpoint is not the step's stored shape"))
        catch case _: JsonReaderException => Left(RunSteps.Feedback("the checkpoint is not the step's stored shape"))
      def write(value: A): Checkpoint.Output = Words.output(writeToString(encoded(value)))

  private object Words extends Newtype[String, Pure]:
    def raw(output: Checkpoint.Output): String = unwrap(lift.carried(output))
    def output(document: String): Checkpoint.Output = Checkpoint.Output.lift.carried(carry(document))

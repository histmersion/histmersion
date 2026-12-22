package com.histmersion
package domain.research.workflows

import domain.automation.agents.{Checkpoint, RunService, RunSteps}
import domain.automation.approvals.ApprovalService
import domain.automation.goals.{GoalService, StoredGoal}
import domain.automation.subjects.{AgentRun, Approval, Goal, OpenWork, Proposal, Subject}
import domain.automation.worklists.{QueueItem, QueueService}
import domain.kernel.creator.Creator
import domain.kernel.paging.Paging
import domain.kernel.principal.Principal
import domain.kernel.problem.{Outcome, Problem, Problems}
import domain.library.search.{Facet, Filter, SearchService}
import domain.library.sources.SourceService
import domain.research.articles.{ArticleService, CritiqueService, PutControllers, Slug}
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector
import util.runtime.Live

import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
import io.github.iltotore.iron.constraint.any.Pure

import java.time.Clock

import scala.annotation.tailrec

final class PlannedAreas(
    settings: Live[ProposeArticles.Settings],
    site: PlannedAreas.Site,
    planned: ProposeArticles.Planned,
    clock: Clock
) extends ProposeArticles.Owner:
  import PlannedAreas.*

  def load(record: RunService.Record): Either[Problems, ProposeArticles.Loaded] =
    val asked = Goal.Slug.lift.carried(record.row.target)
    for
      named <- Goal.Slug.named(asked).toRight(NonEmptyVector.one(Refused.Unnamed(asked)))
      state <- site.goals.snapshot
      goal <- GoalService.State.located(state, named).toRight(NonEmptyVector.one(Refused.Missing(named)))
      area = goal.goal.slug +: family(state, goal)
      linked = area
        .flatMap(slug =>
          GoalService.State
            .located(state, slug)
            .toVector
            .flatMap(_.links.filter(_.kind == Goal.Link.Kind.Article).map(_.ref))
        )
        .distinct
      articles <- reading(record, Grant.ResearchRead)(existing(linked))
      later <- planned.planned(area)
      topics <- vocabulary(record, Facet.Field.Topics)
      tags <- vocabulary(record, Facet.Field.Tags)
    yield ProposeArticles.Loaded(
      slug = goal.goal.slug,
      title = goal.goal.title,
      notes = goal.notes,
      tags = goal.tags,
      regions = goal.regions,
      periodStart = goal.period.flatMap(_.start),
      periodEnd = goal.period.flatMap(_.end),
      articles = articles ++ later.filterNot(plan => articles.exists(_.slug == plan.slug)),
      queries = goal.links.filter(_.kind == Goal.Link.Kind.Query).map(link => OpenWork.Text.lift.carried(link.ref)),
      topics = topics,
      vocabulary = tags
    )

  private def existing(refs: Vector[Subject]): Either[Problems, Vector[ArticlePlanning.Existing]] =
    refs.foldLeft[Either[Problems, Vector[ArticlePlanning.Existing]]](Right(Vector.empty)) { (done, ref) =>
      done.flatMap { found =>
        Slug.parsed(Slug.Asked.lift.carried(ref)) match
          case Left(_)     => Right(found)
          case Right(slug) =>
            site.articles.load(slug).flatMap {
              case None          => Right(found)
              case Some(article) =>
                CritiqueService
                  .cited(site.sources, article)
                  .map(cited => found :+ ArticlePlanning.Existing(article.slug, article.title, article.filter, cited))
            }
      }
    }

  private def family(state: GoalService.State, goal: StoredGoal): Vector[Goal.Slug] =
    @tailrec
    def up(at: StoredGoal, found: Vector[Goal.Slug], depth: Int): Vector[Goal.Slug] =
      GoalService.State.parent(state, at).flatMap(slug => GoalService.State.located(state, slug)) match
        case Some(parent) if depth < Depth => up(parent, found :+ parent.goal.slug, depth + 1)
        case Some(_) | None                => found
    @tailrec
    def down(open: List[(StoredGoal, Int)], found: Vector[Goal.Slug]): Vector[Goal.Slug] = open match
      case Nil                 => found
      case (at, depth) :: rest =>
        val children = if depth >= Depth then Vector.empty else GoalService.State.children(state, at)
        down(children.toList.map(_ -> (depth + 1)) ++ rest, found ++ children.map(_.goal.slug))
    (up(goal, Vector.empty, 0) ++ down(List(goal -> 0), Vector.empty)).distinct.filterNot(_ == goal.goal.slug)

  private def vocabulary(record: RunService.Record, field: Facet.Field): Either[Problems, Vector[OpenWork.Text]] =
    reading(record, Grant.LibraryRead)(
      for
        size <- Paging.Size.lift.parsed(settings.current.vocabulary).left.map(PutControllers.refused)
        rows <- site.search.facets(Facet.Asked(field, None, Filter.everything, size))
      yield rows.map(row => OpenWork.Text.lift.carried(row.value))
    )

  def record(record: RunService.Record, plan: Proposal.Planned, writes: RunSteps.Writes)(using
      Creator
  ): Either[Problems, ProposeArticles.Recorded] =
    if plan.articles.isEmpty then Right(ProposeArticles.Recorded(None, Words.line(Words.nothing)))
    else
      val payload = site.proposals.subject(Proposal.Articles(plan))
      writes.write(Checkpoint.Output.lift.carried(payload))(
        site.approvals
          .open(
            ApprovalService.Proposed(
              kind = Plan,
              subject = plan.goal,
              run = Some(Words.run(record)),
              seq = None,
              payload = payload
            )
          )
          .map(opened => ProposeArticles.Recorded(Some(opened.id), Words.line(Words.waits(opened.id))))
      )(ProposeArticles.Recorded(None, Words.line(Words.dry)))

  def close(
      record: RunService.Record,
      plan: Proposal.Planned,
      recorded: ProposeArticles.Recorded,
      writes: RunSteps.Writes,
      observations: RunSteps.Observations
  )(using Creator): Either[Problems, RunJobs.Progress] =
    val line = Words.closing(plan, recorded.line, record)
    for
      _ <- writes.write(Words.document(line))(
        site.queues
          .addition(
            QueueItem.Addition(
              list = QueueItem.List.Log,
              text = QueueItem.Text.lift.carried(line),
              topic = Some(QueueItem.Topic.day(clock)),
              status = QueueItem.Status.Open,
              reason = None,
              createdAt = None,
              goal = Some(Goal.Slug.lift.carried(plan.goal)),
              job = Some(QueueItem.Job.lift.carried(Words.run(record)))
            )
          )
          .map(_ => ())
      )(())
      _ <- observations.finished(line, None)
    yield line

  private def reading[A](record: RunService.Record, grant: Grant[?])(
      work: => Either[Problems, A]
  ): Either[Problems, A] =
    site.authorizer.lend(grant, record.row.starter.getOrElse(Principal.Anonymous))(work).flatten

object PlannedAreas:
  final case class Site(
      goals: GoalService,
      articles: ArticleService,
      sources: SourceService,
      search: SearchService,
      approvals: ApprovalService,
      proposals: ApprovalService.Proposals,
      queues: QueueService,
      authorizer: Authorizer
  )

  enum Refused extends Problem derives CanEqual:
    case Unnamed(slug: Goal.Slug)
    case Missing(slug: Goal.Slug)

    def outcome: Outcome = this match
      case Unnamed(_) => Outcome.Usage
      case Missing(_) => Outcome.NotFound

  private def Plan: Approval.Kind = Approval.Kind("article-plan")
  private def Depth: Int = 16

  private object Words extends Newtype[String, Pure]:
    private def raw[A, C](value: A)(using Newtype.Lift[A, String, C]): String = unwrap(lift.carried(value))

    private[PlannedAreas] def nothing: String = "nothing survived the checks; no approval was opened"
    private[PlannedAreas] def dry: String = "no approval opened (dry run: nothing was written)"
    private[PlannedAreas] def waits(id: Approval.Id): String = s"approval ${id.shown} waits for a person"
    private[PlannedAreas] def line(text: String): ProposeArticles.Line = ProposeArticles.Line.lift.carried(carry(text))
    private[PlannedAreas] def run(record: RunService.Record): AgentRun.Id =
      AgentRun.Id.lift.carried(carry(record.row.id.shown))
    private[PlannedAreas] def document(line: RunJobs.Progress): Checkpoint.Output =
      Checkpoint.Output.lift.carried(carry(writeToString(raw(line))))

    private[PlannedAreas] def closing(
        plan: Proposal.Planned,
        outcome: ProposeArticles.Line,
        record: RunService.Record
    ): RunJobs.Progress =
      val count = plan.articles.size
      RunJobs.Progress.lift.carried(
        carry(
          s"propose-articles ${raw(plan.goal)}: $count article${if count == 1 then "" else "s"} proposed, " +
            s"${plan.dropped.size} dropped — ${raw(outcome)} (agent run ${record.row.id.shown.take(8)})"
        )
      )

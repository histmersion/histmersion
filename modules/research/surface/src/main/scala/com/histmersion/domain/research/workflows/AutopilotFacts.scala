package com.histmersion
package domain.research.workflows

import domain.automation.agents.{OutputComparison, RunOptions, RunService, StepJournal}
import domain.automation.approvals.ApprovalService
import domain.automation.autopilot.{ArticlePlanCheck, ArticlePublishCheck, AutopilotPolicy, CheckedDecisions, Ruling}
import domain.automation.subjects.{AgentRun, Proposal}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.research.articles.Slug
import kernel.Newtype
import util.jobs.RunJobs
import util.runtime.Live

import io.github.iltotore.iron.constraint.any.Pure

import java.util.UUID

import scala.util.Try

final class AutopilotFacts(
    proposals: ApprovalService.Proposals,
    runs: RunService,
    journal: StepJournal,
    codecs: CompileArticle.Codecs,
    options: RunOptions.Reader,
    site: AreaPlanner.Site,
    least: Live[AutopilotFacts.Least]
) extends CheckedDecisions.Facts:
  def plan(record: ApprovalService.Record): Either[Problems, Option[ArticlePlanCheck]] =
    proposals.read(record).flatMap {
      case ApprovalService.Content.Subject(Proposal.Articles(planned)) =>
        run(record).flatMap {
          case None        => Right(None)
          case Some(found) =>
            options.read(found.row.params).map { read =>
              val floor = read.minSources
                .map(AutopilotPolicy.Count.lift.carried(_))
                .getOrElse(least.current.plan)
              val reach = site.reaching(found, ArticlePlanning.Count.lift.carried(floor))
              Some(
                ArticlePlanCheck(
                  planned.articles.map(article =>
                    ArticlePlanCheck.Article(
                      Ruling.Slug.lift.carried(article.slug),
                      availability(found, AutopilotFacts.Words.slug(article.slug)),
                      AutopilotPolicy.Count.lift.carried(reach(ArticlePlanning.filter(article.filter)).hits)
                    )
                  ),
                  floor
                )
              )
            }
        }
      case ApprovalService.Content.Subject(_) | ApprovalService.Content.Source(_) | ApprovalService.Content.Plan(_) =>
        Right(None)
    }

  def publish(record: ApprovalService.Record): Either[Problems, Option[ArticlePublishCheck]] =
    proposals.read(record).flatMap {
      case ApprovalService.Content.Subject(Proposal.Published(draft)) =>
        run(record).flatMap {
          case None        => Right(None)
          case Some(found) =>
            journal.attempts(found.row.id).map { attempts =>
              val steps = OutputComparison.Run(found.row.id, OutputComparison.Label("compile"), attempts)
              val snapshot = steps.output(CompileArticle.Step.snapshot, codecs.snapshot)
              val reached = steps.output(CompileArticle.Step.filter, codecs.found)
              Some(
                ArticlePublishCheck(
                  name = Ruling.Slug.lift.carried(draft.slug),
                  change =
                    if AutopilotFacts.Words.creates(draft) then ArticlePublishCheck.Change.Create
                    else ArticlePublishCheck.Change.Update,
                  filter =
                    if snapshot.exists(_.filter.nonEmpty) then ArticlePublishCheck.Filter.Recorded
                    else ArticlePublishCheck.Filter.Unrecorded,
                  hits = reached.map(found => AutopilotPolicy.Count.lift.carried(found.total)),
                  problems = draft.problems.map(Ruling.Problem.lift.carried(_)),
                  cited = AutopilotPolicy.Count.size(draft.cited.distinct),
                  slug = availability(found, AutopilotFacts.Words.slug(draft.slug)),
                  least = least.current.publish
                )
              )
            }
        }
      case ApprovalService.Content.Subject(_) | ApprovalService.Content.Source(_) | ApprovalService.Content.Plan(_) =>
        Right(None)
    }

  private def availability(record: RunService.Record, asked: Option[Slug]): ArticlePlanCheck.Availability =
    asked match
      case Some(slug) if site.free(record, slug) => ArticlePlanCheck.Availability.Free
      case Some(_) | None                        => ArticlePlanCheck.Availability.Taken

  private def run(record: ApprovalService.Record): Either[Problems, Option[RunService.Record]] =
    record.proposed.run.flatMap(AutopilotFacts.Words.row) match
      case None     => Right(None)
      case Some(id) => runs.found(id).map(Some(_))

object AutopilotFacts:
  final case class Least(plan: AutopilotPolicy.Count, publish: AutopilotPolicy.Count) derives CanEqual

  private object Words extends Newtype[String, Pure]:
    private[AutopilotFacts] def row(id: AgentRun.Id): Option[Id[RunJobs.Row]] =
      Try(UUID.fromString(unwrap(lift.carried(id)))).toOption.map(Id.of[RunJobs.Row])
    private[AutopilotFacts] def slug[A](value: A)(using source: Newtype.Lift[A, String, Pure]): Option[Slug] =
      Slug.parsed(Slug.Asked.lift.carried(carry(unwrap(lift.carried(value))))).toOption
    private[AutopilotFacts] def creates(draft: Proposal.Draft): Boolean = unwrap(lift.carried(draft.mode)) == "create"

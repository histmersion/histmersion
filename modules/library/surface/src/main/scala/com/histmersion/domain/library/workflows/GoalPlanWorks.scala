package com.histmersion
package domain.library.workflows

import domain.automation.goals.{GoalPlanService, GoalRecordService, StoredGoal}
import domain.automation.subjects.{AgentRun, Goal, OpenWork, Subject}
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.acquisition.{Identifier, Work, Worklist, WorklistService}
import domain.library.sources.{Source, SourceService}
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

final class GoalPlanWorks(
    sources: SourceService,
    worklist: WorklistService,
    goals: GoalRecordService,
    authorizer: Authorizer
) extends GoalPlanService.Works:
  def link(run: AgentRun.Id, goal: Goal.Slug, work: OpenWork.Work)(using
      granted: Granted.ResearchWrite,
      creator: Creator
  ): Either[Problems, GoalPlanService.Linked] = authorizer
    .lend(Grant.LibraryWrite, granted.principal) {
      val written = Work.Written.lift.carried(work.doi)
      for
        doi <- Work.Doi.parsed(written).toRight(NonEmptyVector.one(Identifier.Problem.Unrecognised(written)))
        held <- sources.holdingDois(Set(Source.Doi.lift.carried(doi)))
        linked <- held.get(Source.Doi.lift.carried(doi)) match
          case Some(key) =>
            goals
              .link(
                goal,
                Goal.Link.Kind.Source,
                Subject.lift.carried(key),
                Some(StoredGoal.Notes.lift.carried(work.why))
              )
              .map(_ => GoalPlanService.Linked.Source)
          case None =>
            for
              acquired <- worklist.acquire(
                doi,
                Worklist.Added(
                  text = GoalPlanWorks.Text.acquire(work, goal),
                  topic = Some(GoalPlanWorks.Text.topic(goal)),
                  status = Worklist.Status.Open,
                  reason = None,
                  created = None,
                  goal = Some(Worklist.Goal.lift.carried(goal)),
                  job = Some(Worklist.Job.lift.carried(run)),
                  creator = creator
                )
              )
              _ <- goals.link(
                goal,
                Goal.Link.Kind.QueueItem,
                GoalPlanWorks.Text.item(acquired.item.id),
                Some(StoredGoal.Notes.lift.carried(doi))
              )
            yield GoalPlanService.Linked.Acquisition
      yield linked
    }
    .flatten

object GoalPlanWorks:
  private object Text extends Newtype[String, Pure]:
    def acquire(work: OpenWork.Work, goal: Goal.Slug): Worklist.Text =
      val author = work.authors.headOption.map(first => first.shown + (if work.authors.size > 1 then " et al." else ""))
      val heading = (author.toVector ++ work.year.map(year => s"(${year.shown})")).mkString(" ")
      val title = work.title.fold(work.doi.shown)(_.shown)
      val why = Option(work.why.shown.trim).filter(_.nonEmpty).fold("")(value => s": $value")
      Worklist.Text.lift.carried(
        carry(
          s"${if heading.isEmpty then "" else s"$heading. "}$title. https://doi.org/${work.doi.shown} — for goal ${goal.shown}$why"
        )
      )
    def topic(goal: Goal.Slug): Worklist.Topic = Worklist.Topic.lift.carried(carry(s"goal ${goal.shown}"))
    def item(id: Worklist.Id): Subject = Subject.lift.carried(carry(id.shown))

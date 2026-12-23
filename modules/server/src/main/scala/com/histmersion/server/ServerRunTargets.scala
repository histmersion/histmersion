package com.histmersion
package server

import domain.automation.agents.RunAdmission
import domain.automation.goals.{GoalRecordService, GoalService}
import domain.automation.managers.{Manager, ManagerService}
import domain.automation.subjects.Goal
import domain.automation.workflows.WorkflowDefinition
import domain.kernel.problem.Problems
import domain.library.{Citekey, LibraryControllers}
import domain.library.sources.{Source, SourceService}
import domain.research.articles.{Article, ArticleService, Slug}
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector

final class ServerRunTargets(
    sources: SourceService,
    articles: ArticleService,
    goals: GoalService,
    managers: Option[ManagerService]
) extends RunAdmission.Targets:
  def canonical(
      kind: WorkflowDefinition.Target,
      presence: WorkflowDefinition.Presence,
      target: RunJobs.Target
  ): Either[Problems, RunJobs.Target] = kind match
    case WorkflowDefinition.Target.Source  => source(target)
    case WorkflowDefinition.Target.Article => article(target, presence)
    case WorkflowDefinition.Target.Goal    =>
      goal(RunJobs.Goal.lift.carried(target)).map(RunJobs.Target.lift.carried(_))
    case WorkflowDefinition.Target.Manager => manager(target)

  def goal(named: RunJobs.Goal): Either[Problems, RunJobs.Goal] =
    val asked = Goal.Slug.lift.carried(named)
    for
      state <- goals.snapshot
      stored <- GoalRecordService.located(state, Goal.Slug.stated(asked).getOrElse(asked))
    yield RunJobs.Goal.lift.carried(stored.goal.slug)

  private def source(target: RunJobs.Target): Either[Problems, RunJobs.Target] =
    for
      asked <- Citekey.lift
        .parsed(target)
        .left
        .map(refusal => NonEmptyVector.one(LibraryControllers.Problem.Malformed(refusal.newtype)))
      current <- sources.current(asked)
      found <- current.toRight(NonEmptyVector.one(Source.Problem.Missing(asked)))
    yield RunJobs.Target.lift.carried(found)

  private def article(target: RunJobs.Target, presence: WorkflowDefinition.Presence): Either[Problems, RunJobs.Target] =
    for
      asked <- Slug
        .parsed(Slug.Asked.lift.carried(target))
        .left
        .map(refusal => NonEmptyVector.one(LibraryControllers.Problem.Malformed(refusal.newtype)))
      slug <- articles.canonical(asked)
      stored <- articles.load(slug)
      _ <- (presence, stored) match
        case (WorkflowDefinition.Presence.Required, None) => Left(NonEmptyVector.one(Article.Problem.Missing(slug)))
        case (WorkflowDefinition.Presence.Required, Some(_)) | (WorkflowDefinition.Presence.Optional, _) => Right(())
    yield RunJobs.Target.lift.carried(slug)

  private def manager(target: RunJobs.Target): Either[Problems, RunJobs.Target] =
    managers.fold[Either[Problems, RunJobs.Target]](Right(target))(service =>
      service.found(Manager.Id.lift.carried(target)).map(_ => target)
    )

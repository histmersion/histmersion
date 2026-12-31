package com.histmersion
package server

import config.automation.AutoApprovalsConfig
import domain.automation.agents.{ApprovalCheckpoint, RunOptionsParser}
import domain.automation.approvals.{ApprovalControllers, ApprovalService}
import domain.automation.autopilot.{ApprovalOwners, AutopilotGoals, AutopilotPolicy, CheckedDecisions}
import domain.automation.focus.FocusService
import domain.automation.goals.GoalService
import domain.automation.managers.ManagerService
import domain.automation.workflows.Housework
import domain.automation.worklists.QueueService
import domain.library.search.SearchService
import domain.research.articles.ArticleService
import domain.research.workflows.{AreaPlanner, AutopilotFacts, ResearchStorage}
import operations.grant.Authorizer
import util.database.SharedTransactor
import util.runtime.Live

import java.time.Clock

import scala.caps.SharedCapability

final class AutopilotWiring(
    transaction: SharedTransactor,
    approvals: ApprovalService,
    proposals: ApprovalService.Proposals,
    effects: ApprovalService.Effects,
    controllers: ApprovalControllers,
    goals: GoalService,
    focus: FocusService,
    storage: RunStorage,
    managers: ManagerService,
    queues: QueueService,
    articles: ArticleService,
    search: SearchService,
    authorizer: Authorizer,
    settings: Live[AutoApprovalsConfig.Settings],
    clock: Clock
) extends SharedCapability:
  def owners: CheckedDecisions.Owners = ApprovalOwners(storage.runs, managers)

  def decisions: CheckedDecisions =
    val read = settings
    CheckedDecisions(
      transaction,
      approvals,
      AutopilotFacts(
        proposals,
        storage.runs,
        storage.journal,
        ResearchStorage.compileArticle(ApprovalCheckpoint.codec),
        RunOptionsParser,
        AreaPlanner.Site(articles, search, authorizer),
        new Live[AutopilotFacts.Least]:
          def current: AutopilotFacts.Least =
            AutopilotFacts.Least(plan = read.current.planLeast, publish = read.current.publishLeast)
      ),
      AutopilotGoals(proposals, goals, focus),
      owners,
      effects,
      clock
    )

  def entries: Vector[Housework] =
    val read = settings
    Vector(
      AutoApprovals(
        decisions,
        owners,
        Some(managers),
        queues,
        authorizer,
        new Live[CheckedDecisions.Rules]:
          def current: CheckedDecisions.Rules = read.current.rules
        ,
        clock
      ),
      ApprovalDigestTick(
        controllers,
        queues,
        ApprovalDigestTick.ManagerHolds(managers, storage.runs),
        new Live[AutopilotPolicy.Hour]:
          def current: AutopilotPolicy.Hour = read.current.digestHour
        ,
        clock
      )
    )

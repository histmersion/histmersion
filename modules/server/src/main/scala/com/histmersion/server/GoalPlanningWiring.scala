package com.histmersion
package server

import api.automation.goals.PlanAnswer
import domain.automation.agents.RunSelection
import domain.automation.agents.generation.Canonical
import domain.automation.approvals.ApprovalService
import domain.automation.goals.{
  GoalPlanner,
  GoalPlanning,
  GoalPlanService,
  GoalPlanStorage,
  GoalRecordService,
  GoalService,
  GoalsFile
}
import domain.automation.models.JsonAnswer
import domain.automation.worklists.QueueService
import domain.library.acquisition.{Discovery, WorklistService}
import domain.library.search.SearchService
import domain.library.sources.SourceService
import domain.library.workflows.{GoalPlanningLookup, GoalPlanningServices, GoalPlanWorks}
import operations.grant.Authorizer
import operations.registry.Answers
import util.database.{Savepoints, SharedTransactor}
import util.runtime.Live

import java.time.Clock

import scala.caps.SharedCapability

final class GoalPlanningWiring(
    goals: GoalService,
    records: GoalRecordService,
    sources: SourceService,
    worklist: WorklistService,
    queues: QueueService,
    search: SearchService,
    titles: GoalsFile.Titles,
    proposals: ApprovalService.Proposals,
    transaction: SharedTransactor & Savepoints,
    discovery: Discovery,
    authorizer: Authorizer,
    answers: Answers,
    settings: Live[GoalPlanning.Settings],
    selection: RunSelection,
    canonical: Canonical,
    clock: Clock
) extends SharedCapability:
  def program: GoalPlanning =
    val codecs = GoalPlanStorage()
    val plans =
      GoalPlanService(transaction, goals, records, GoalPlanWorks(sources, worklist, records, authorizer), clock)
    GoalPlanning(
      GoalPlanningServices(goals, plans, titles, search, proposals, queues, authorizer, clock),
      GoalPlanner(
        goals,
        GoalPlanningLookup.identifiers,
        canonical,
        GoalPlanner.answer(JsonAnswer.of[PlanAnswer](GoalPlanner.shape)),
        codecs,
        settings,
        GoalPlanner.Selection(selection),
        authorizer
      ),
      GoalPlanningLookup(discovery, authorizer, answers),
      codecs
    )

object GoalPlanningWiring:
  final case class Inputs(settings: Live[GoalPlanning.Settings], canonical: Canonical)

package com.histmersion
package server

import api.library.agents.AcquisitionAnswer
import domain.automation.agents.{RunOptionsParser, RunSelection}
import domain.automation.agents.generation.Canonical
import domain.automation.goals.{GoalRecordService, GoalService}
import domain.automation.models.JsonAnswer
import domain.automation.worklists.QueueService
import domain.library.acquisition.{CandidateService, Discovery, Fetching, Sweeping, WorklistService}
import domain.library.ingest.Ingest
import domain.library.sources.SourceService
import domain.library.workflows.{AcquisitionSweep, WorkflowStorage}
import domain.library.workflows.acquire.{AcquisitionPlanner, AcquisitionServices, AcquisitionUpstream, Ingester, Legal}
import operations.grant.Authorizer
import operations.registry.Answers
import util.database.Savepoints
import util.runtime.Live

import java.time.Clock

import scala.caps.SharedCapability

final class AcquisitionWiring(
    goals: GoalService,
    goalRecords: GoalRecordService,
    sources: SourceService,
    candidates: CandidateService,
    sweeping: Sweeping,
    discovery: Discovery,
    fetching: Fetching,
    queue: Ingest.Queue,
    worklist: WorklistService,
    queues: QueueService,
    transaction: Savepoints,
    authorizer: Authorizer,
    answers: Answers,
    settings: Live[AcquisitionSweep.Settings],
    selection: RunSelection,
    canonical: Canonical.Source,
    ingests: AcquisitionSweep.Ingests,
    backlogs: Option[AcquisitionSweep.Backlog],
    clock: Clock
) extends SharedCapability:
  def program: AcquisitionSweep =
    val codecs = WorkflowStorage.acquisition
    val owner = AcquisitionServices(
      goals,
      goalRecords,
      sources,
      candidates,
      sweeping.publication,
      queue.publisher,
      discovery.publication,
      worklist,
      queues,
      transaction,
      authorizer,
      answers,
      settings,
      RunOptionsParser,
      backlogs = backlogs,
      ingests,
      clock
    )
    AcquisitionSweep(
      owner,
      AcquisitionUpstream(Some(sweeping), discovery, authorizer, answers, settings),
      AcquisitionPlanner(
        canonical,
        AcquisitionPlanner.ranked(JsonAnswer.of[AcquisitionAnswer.Ranking](AcquisitionPlanner.shape)),
        codecs,
        settings,
        selection
      ),
      Ingester(owner, Legal(discovery, fetching, queue, authorizer), transaction, codecs, RunOptionsParser, answers),
      codecs,
      RunOptionsParser
    )

object AcquisitionWiring:
  final case class Inputs(settings: Live[AcquisitionSweep.Settings])

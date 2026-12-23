package com.histmersion
package config.automation

import domain.automation.models.PlanPool
import domain.automation.scheduler.{Pass, Ranking, SchedulerService, Snapshot}
import domain.automation.workflows.{ManagerKindDefinition, ObjectiveProgress}
import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.boundary.config.NewtypeConfig.given
import util.nonempty.NonEmptyVector

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

final case class SchedulerConfig(
    strategy: Ranking.Strategy.Wire,
    agingHours: Ranking.Hours,
    maxWaitHours: Ranking.Hours,
    minShare: Ranking.Fraction,
    typeWeights: Ranking.Spec,
    typePriorities: Ranking.Spec,
    poolOvercommit: Pass.Places,
    gatheringSlots: Ranking.Slots,
    shareWindow: Ranking.Slots
) derives ConfigReader:
  def settings(
      maxRuns: Pass.Places,
      minSources: ObjectiveProgress.Count,
      known: Vector[ManagerKindDefinition.JobType]
  ): Either[Problems, SchedulerService.Settings] =
    for
      chosen <- Ranking.Strategy.read(strategy).toRight(NonEmptyVector.one(SchedulerConfig.Refused.Strategy(strategy)))
      weights <- Ranking.weights(typeWeights, known)
      priorities <- Ranking.priorities(typePriorities, known)
    yield SchedulerService.Settings(
      ranking = Ranking.Settings(
        strategy = chosen,
        agingHours = agingHours,
        maxWaitHours = maxWaitHours,
        minShare = Ranking.Permille.of(minShare),
        gatheringSlots = gatheringSlots,
        priorities = priorities,
        weights = weights
      ),
      maxRuns = maxRuns,
      overcommit = Pass.Percent.times(poolOvercommit),
      limits = Snapshot.Limits(managerRuns = maxRuns, minSources = minSources, shareWindow = shareWindow)
    )

object SchedulerConfig:
  enum Refused extends Problem derives CanEqual:
    case Strategy(asked: Ranking.Strategy.Wire)

    def outcome: Outcome = Outcome.Usage

  final case class PlanCalls(maxCallsInFlight: Pass.Places) derives ConfigReader

  def poolCaps(root: Config): Either[ConfigDecodingError, Map[Pass.Pool, Pass.Places]] =
    for
      claude <- ConfigReader[PlanCalls].from(root.getValue("histmersion.agents.quota.claude-plan"))
      chatgpt <- ConfigReader[PlanCalls].from(root.getValue("histmersion.agents.quota.chatgpt-plan"))
    yield Map(
      Pass.Pool.lift.rewrapped(PlanPool.ClaudePlan.pool) -> claude.maxCallsInFlight,
      Pass.Pool.lift.rewrapped(PlanPool.ChatgptPlan.pool) -> chatgpt.maxCallsInFlight
    )

  final case class Seed(minSources: ObjectiveProgress.Count) derives ConfigReader
  final case class Agents(maxConcurrentRuns: Pass.Places, scheduler: SchedulerConfig, seed: Seed) derives ConfigReader
  final case class Root(histmersion: RootAgents) derives ConfigReader
  final case class RootAgents(agents: Agents) derives ConfigReader

  final case class Read(scheduler: SchedulerConfig, maxRuns: Pass.Places, minSources: ObjectiveProgress.Count):
    def settings(known: Vector[ManagerKindDefinition.JobType]): Either[Problems, SchedulerService.Settings] =
      scheduler.settings(maxRuns, minSources, known)

  def read(root: Config): Either[ConfigDecodingError, Read] =
    ConfigReader[Root].from(root.root).map { found =>
      val agents = found.histmersion.agents
      Read(agents.scheduler, agents.maxConcurrentRuns, agents.seed.minSources)
    }

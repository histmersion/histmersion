package com.histmersion
package config.automation

import domain.automation.autopilot.{AutoDecisions, AutopilotPolicy, CheckedDecisions}
import kernel.Newtype
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.github.iltotore.iron.constraint.any.Pure
import org.ekrich.config.Config

import java.util.Locale

final case class AutoApprovalsConfig(
    articlePlan: AutoApprovalsConfig.Mode,
    goalPlan: AutoApprovalsConfig.Mode,
    articlePublish: AutoApprovalsConfig.Mode,
    auto: AutoApprovalsConfig.Auto
) derives ConfigReader

object AutoApprovalsConfig:
  type Mode = Mode.T
  object Mode extends Newtype[String, Pure]:
    def decisions(mode: Mode): AutoDecisions.Mode =
      if Set("auto", "checked").contains(unwrap(mode).trim.toLowerCase(Locale.ROOT)) then AutoDecisions.Mode.Automatic
      else AutoDecisions.Mode.Manual

  type Share = Share.T
  object Share extends Newtype[Double, Pure]:
    def perMille(share: Share): AutoDecisions.Share =
      val scaled = unwrap(share) * 1000d
      AutoDecisions.Share.lift.carried(
        Mille.of(if scaled.isNaN || scaled <= 0d then 0 else scaled.round.min(Int.MaxValue.toLong).toInt)
      )

  private object Mille extends Newtype[Int, Pure]:
    private[AutoApprovalsConfig] def of(perMille: Int): T = carry(perMille)

  final case class Auto(
      articlesPerGoalPerDay: AutoDecisions.Count,
      publishPerDay: AutoDecisions.Count,
      goalPlansPerDay: AutoDecisions.Count,
      publishMinSources: AutopilotPolicy.Count,
      maxGoalDepth: AutopilotPolicy.Count,
      goalPlansBacklogShare: Share,
      goalPlansCeiling: AutoDecisions.Count,
      publishBacklogShare: Share,
      publishCeiling: AutoDecisions.Count,
      perTick: AutopilotPolicy.Count
  ) derives ConfigReader

  final case class Autopilot(
      maxUnfinishedGoals: AutopilotPolicy.Count,
      maxOpenSubGoals: AutopilotPolicy.Count,
      digestHour: AutopilotPolicy.Hour
  ) derives ConfigReader

  final case class Seed(minSources: AutopilotPolicy.Count) derives ConfigReader
  final case class Agents(approvals: AutoApprovalsConfig, autopilot: Autopilot, seed: Seed) derives ConfigReader
  final case class RootAgents(agents: Agents) derives ConfigReader
  final case class Root(histmersion: RootAgents) derives ConfigReader

  final case class Settings(
      rules: CheckedDecisions.Rules,
      planLeast: AutopilotPolicy.Count,
      publishLeast: AutopilotPolicy.Count,
      digestHour: AutopilotPolicy.Hour
  ) derives CanEqual

  def settings(root: Config): Either[ConfigDecodingError, Settings] =
    ConfigReader[Root].from(root.root).map(found => of(found.histmersion.agents))

  def of(agents: Agents): Settings =
    val approvals = agents.approvals
    val auto = approvals.auto
    Settings(
      rules = CheckedDecisions.Rules(
        plan = AutoDecisions(
          Mode.decisions(approvals.articlePlan),
          perDay = auto.articlesPerGoalPerDay,
          share = Share.perMille(Share(0d)),
          ceiling = auto.articlesPerGoalPerDay
        ),
        publish = AutoDecisions(
          Mode.decisions(approvals.articlePublish),
          perDay = auto.publishPerDay,
          share = Share.perMille(auto.publishBacklogShare),
          ceiling = auto.publishCeiling
        ),
        goal = AutoDecisions(
          Mode.decisions(approvals.goalPlan),
          perDay = auto.goalPlansPerDay,
          share = Share.perMille(auto.goalPlansBacklogShare),
          ceiling = auto.goalPlansCeiling
        ),
        deepest = auto.maxGoalDepth,
        most = auto.perTick,
        unfinished = agents.autopilot.maxUnfinishedGoals,
        openSubGoals = agents.autopilot.maxOpenSubGoals
      ),
      planLeast = agents.seed.minSources,
      publishLeast = auto.publishMinSources,
      digestHour = agents.autopilot.digestHour
    )

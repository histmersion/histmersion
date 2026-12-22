package com.histmersion
package domain.automation.managers

import domain.automation.agents.AgentRole
import domain.automation.models.ModelRef
import domain.automation.subjects.{Approval, Goal}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

object Manager:
  type Id = Id.T
  object Id extends Newtype[String, Pure]

  final case class Config(
      maxRuns: Option[Config.Count],
      maxOpen: Option[Config.Count],
      rounds: Option[Config.Count],
      maxRunsPerArticle: Option[Config.Count],
      noProgressRuns: Option[Config.Count],
      reopenLimit: Option[Config.Count],
      cooldownMinutes: Option[Config.Minutes],
      lowWater: Option[Config.Count],
      refillBatch: Option[Config.Count],
      maxFailures: Option[Config.Count],
      budgetUsd: Option[Config.Usd],
      includeTags: Option[Vector[Config.Tag]],
      includeGoal: Option[Goal.Slug],
      models: Option[Vector[Config.Override]],
      staleAfterDays: Option[Config.Days],
      inferFilter: Option[Config.Flag],
      minSources: Option[Config.Count],
      maxArticles: Option[Config.Count],
      sweeps: Option[Vector[Config.Sweep]],
      autoIngest: Option[Config.Flag],
      autoIngestPerDay: Option[Config.Count],
      dailyUsd: Option[Config.Usd],
      autoApprove: Option[Config.Flag],
      extendMinNew: Option[Config.Count]
  ) derives CanEqual

  object Config:
    type Count = Count.T
    object Count extends Newtype[Int, Pure]
    type Minutes = Minutes.T
    object Minutes extends Newtype[Int, Pure]
    type Days = Days.T
    object Days extends Newtype[Int, Pure]
    type Usd = Usd.T
    object Usd extends Newtype[Double, Pure]
    type Tag = Tag.T
    object Tag extends Newtype[String, Pure]
    type Flag = Flag.T
    object Flag extends Newtype[Boolean, Pure]
    type Sweep = Sweep.T
    object Sweep extends Newtype[String, Pure]

    final case class Override(role: AgentRole.Name, model: ModelRef.Wire) derives CanEqual

    def empty: Config = Config(
      maxRuns = None,
      maxOpen = None,
      rounds = None,
      maxRunsPerArticle = None,
      noProgressRuns = None,
      reopenLimit = None,
      cooldownMinutes = None,
      lowWater = None,
      refillBatch = None,
      maxFailures = None,
      budgetUsd = None,
      includeTags = None,
      includeGoal = None,
      models = None,
      staleAfterDays = None,
      inferFilter = None,
      minSources = None,
      maxArticles = None,
      sweeps = None,
      autoIngest = None,
      autoIngestPerDay = None,
      dailyUsd = None,
      autoApprove = None,
      extendMinNew = None
    )

  object Item:
    type Id = Id.T
    object Id extends Newtype[Long, Pure]

    type Priority = Priority.T
    object Priority extends Newtype[Int, Pure]

    type State = State.T
    object State extends Newtype[String, Pure]:
      def empty: State = State("{}")

    type StateKey = StateKey.T
    object StateKey extends Newtype[String, Pure]

    final case class Hold(
        until: Option[Hold.Until],
        untilSource: Option[Hold.Source],
        reason: Hold.Reason,
        hint: Option[Hint.Id],
        untilApproval: Option[Approval.Id],
        focus: Option[Hold.Focus]
    ) derives CanEqual

    object Hold:
      type Until = Until.T
      object Until extends Newtype[String, Pure]
      type Source = Source.T
      object Source extends Newtype[String, Pure]
      type Reason = Reason.T
      object Reason extends Newtype[String, Pure]
      type Focus = Focus.T
      object Focus extends Newtype[String, Pure]

  object Hint:
    type Id = Id.T
    object Id extends Newtype[Long, Pure]

    final case class Effect(
        action: Effect.Action,
        targets: Vector[Effect.Target],
        tag: Option[Effect.Tag],
        topic: Option[Effect.Topic],
        goal: Option[Goal.Slug],
        until: Option[Item.Hold.Until],
        untilSource: Option[Item.Hold.Source],
        priority: Option[Item.Priority],
        config: Option[Config]
    ) derives CanEqual

    object Effect:
      type Action = Action.T
      object Action extends Newtype[String, Pure]
      type Target = Target.T
      object Target extends Newtype[String, Pure]
      type Tag = Tag.T
      object Tag extends Newtype[String, Pure]
      type Topic = Topic.T
      object Topic extends Newtype[String, Pure]

package com.histmersion
package domain.automation.subjects

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

enum Proposal:
  case Filter(value: Proposal.Filtered)
  case Articles(value: Proposal.Planned)
  case Published(value: Proposal.Draft)
  case Hint(value: Proposal.Hinted)

  def evidence: Option[OpenWork.Text] = this match
    case Filter(value)    => Some(value.rationale)
    case Articles(value)  => Some(value.rationale)
    case Published(value) => value.summary
    case Hint(value)      => Some(OpenWork.Text.preferred(primary = value.why, fallback = value.text))

object Proposal:
  type Ratio = Ratio.T
  object Ratio extends Newtype[Double, Pure]
  final case class Selection(
      query: Option[OpenWork.Text],
      topics: Vector[OpenWork.Text],
      tags: Vector[OpenWork.Text],
      status: Vector[OpenWork.Text],
      places: Vector[OpenWork.Text],
      authors: Vector[OpenWork.Text],
      from: Option[OpenWork.Number],
      to: Option[OpenWork.Number],
      extraQueries: Vector[OpenWork.Text]
  )
  final case class Filtered(
      slug: Subject,
      filter: Selection,
      rationale: OpenWork.Text,
      total: OpenWork.Number,
      cited: OpenWork.Number,
      citedIn: OpenWork.Number,
      missed: Vector[Subject],
      sample: Vector[Subject]
  )
  final case class Planned(
      goal: Subject,
      rationale: OpenWork.Text,
      articles: Vector[Article],
      dropped: Vector[OpenWork.Issue]
  )
  final case class Article(
      slug: Subject,
      title: OpenWork.Text,
      kind: OpenWork.Text,
      filter: Selection,
      why: OpenWork.Text,
      hits: OpenWork.Number,
      overlap: Ratio,
      overlapWith: Option[Subject]
  )
  final case class Reason(citekey: Subject, reason: OpenWork.Text)
  final case class Draft(
      slug: Subject,
      mode: OpenWork.Text,
      title: OpenWork.Text,
      kind: OpenWork.Text,
      text: OpenWork.Text,
      summary: Option[OpenWork.Text],
      section: Option[OpenWork.Text],
      cited: Vector[Subject],
      notUsed: Vector[Subject],
      problems: Vector[OpenWork.Text],
      filter: OpenWork.Text,
      reasons: Vector[Reason]
  )
  final case class Hinted(
      managerId: Subject,
      hint: OpenWork.ApprovalId,
      text: OpenWork.Text,
      effect: Effect,
      by: OpenWork.Text,
      why: OpenWork.Text
  )
  final case class Effect(
      action: OpenWork.Text,
      targets: Vector[Subject],
      tag: Option[OpenWork.Text],
      topic: Option[OpenWork.Text],
      goal: Option[Goal.Slug],
      until: Option[OpenWork.Text],
      untilSource: Option[Subject],
      priority: Option[OpenWork.Number],
      config: Option[Configuration]
  )
  final case class Model(role: OpenWork.Text, model: OpenWork.Text)
  final case class Configuration(
      maxRuns: Option[OpenWork.Number],
      maxOpen: Option[OpenWork.Number],
      rounds: Option[OpenWork.Number],
      maxRunsPerArticle: Option[OpenWork.Number],
      noProgressRuns: Option[OpenWork.Number],
      reopenLimit: Option[OpenWork.Number],
      cooldownMinutes: Option[OpenWork.Number],
      lowWater: Option[OpenWork.Number],
      refillBatch: Option[OpenWork.Number],
      maxFailures: Option[OpenWork.Number],
      budgetUsd: Option[Ratio],
      includeTags: Option[Vector[OpenWork.Text]],
      includeGoal: Option[Goal.Slug],
      models: Option[Vector[Model]],
      staleAfterDays: Option[OpenWork.Number],
      inferFilter: Option[OpenWork.Flag],
      minSources: Option[OpenWork.Number],
      maxArticles: Option[OpenWork.Number],
      sweeps: Option[Vector[OpenWork.Text]],
      autoIngest: Option[OpenWork.Flag],
      autoIngestPerDay: Option[OpenWork.Number],
      dailyUsd: Option[Ratio],
      autoApprove: Option[OpenWork.Flag],
      extendMinNew: Option[OpenWork.Number]
  )

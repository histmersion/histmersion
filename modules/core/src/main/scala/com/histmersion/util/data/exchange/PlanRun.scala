package com.histmersion
package util.data.exchange
import com.histmersion.util.problem.Problem

import com.histmersion.api.exchange.EditionsPolicy

import com.histmersion.api.exchange.Bundle

import com.histmersion.api.exchange.{IssueCondition, IssueDetail, MergeDecision, MergeIssue, MergePlan}
import com.histmersion.domain.{MergePlanner, MergeSettings}
import com.histmersion.util.data.exchange.BundleEntities
import com.histmersion.util.text.MinHash

import java.util.UUID
import com.histmersion.domain.library.Citekey
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Direction, "pending G12 (a domain names only lower places)")
trait PlanRun:

  def localized(es: BundleEntities, mapped: Map[UUID, UUID]): BundleEntities = es

  def notices: List[PairQuestions.InfoLine] = Nil

  def sketchesWanted(cfg: MergeSettings): Set[Bundle.Source.BodySha256] = Set.empty

  def matchSources(
      sketches: Map[Bundle.Source.BodySha256, MinHash],
      cfg: MergeSettings,
      editions: Option[EditionsPolicy]
  ): List[SourcePair] = Nil

  def sourceQuestions(
      fates: Map[UUID, SourceFate],
      sketches: Map[Bundle.Source.BodySha256, MinHash],
      cfg: MergeSettings,
      questions: PairQuestions
  ): Unit = ()

  def bodyIssue(right: UUID): Option[MergeIssue.Id] = None

  def pairFirst(
      right: Bundle.Source,
      left: Bundle.Source,
      cond: Option[IssueCondition],
      cfg: MergeSettings,
      questions: PairQuestions
  ): Unit = ()

  def labelsTakenFirst(questions: PlanQuestions): Unit = ()

  def citekeyArgument(issue: MergeIssue, decision: MergeDecision): Option[Either[Problem, Unit]] =
    None

  def foldSources(
      right: Bundle.Source,
      left: Bundle.Source,
      citekey: Citekey,
      folds: PlanFolds
  ): Boolean = false

  def renamed(source: UUID, citekey: Citekey): Unit = ()

  def ownerSource(foreign: UUID, kind: Bundle.Kind): Option[UUID] = None

  def bodiesWanted(
      pairs: List[(Bundle.Source, Bundle.Source)]
  ): Set[Bundle.Source.BodySha256] = Set.empty

  def pair(
      right: Bundle.Source,
      left: Bundle.Source,
      cond: Option[IssueCondition],
      bodyIssue: Option[MergeIssue.Id],
      questions: PairQuestions
  ): Unit = ()

  def rowDetail(kind: Bundle.Kind, u: UUID, localized: BundleEntities): Option[IssueDetail] = None

  def conflict(row: MergePlanner.Row, localized: BundleEntities): Option[PlanMerge] = None

  def labelsTaken(questions: PlanQuestions): Unit = ()

  def addedOnBoth(questions: PlanQuestions): Unit = ()

  def argument(issue: MergeIssue, decision: MergeDecision): Option[Either[Problem, Unit]] = None

  def pairIssue(kind: MergeIssue.Kind): Boolean = false

  @tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
  def foldPairFirst(
      right: Bundle.Source,
      left: Bundle.Source,
      keepsBundleBody: Boolean,
      folds: PlanFolds
  ): Unit = ()

  def foldPair(
      right: Bundle.Source,
      left: Bundle.Source,
      alt: Option[MergeDecision.Kind],
      folds: PlanFolds
  ): Unit = ()

  def relabelFirst(fates: Map[UUID, SourceFate], relabels: PlanRelabels): Unit = ()

  def relabel(relabels: PlanRelabels): Unit = ()

  def decided(issue: MergeIssue, folds: PlanFolds): Unit = ()

  def lines(es: BundleEntities, es0: BundleEntities): BundleEntities = es

  def problems(finalEs: BundleEntities, live: UUID => Boolean, writes: UUID => Boolean): List[Problem] = Nil

  def dropped: Set[UUID] = Set.empty

  def fixes: List[MergePlanner.AttestationFix] = Nil

  def tombstones: List[(UUID, Bundle.Kind, UUID)] = Nil

  def bodyRenames: Map[UUID, List[(Bundle.Asset.Name, Bundle.Asset.Name)]] = Map.empty

  def planned(plan: MergePlan): MergePlan = plan

  def relinked(text: Bundle.Article.Body, citekeys: Map[Citekey, Citekey]): Bundle.Article.Body = text

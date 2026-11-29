package com.histmersion
package util.data.exchange

import com.histmersion.api.exchange.Bundle

import com.histmersion.api.exchange.MergeDecision

import com.histmersion.api.exchange.IssueDetail
import com.histmersion.util.data.exchange.BundleEntities

import java.util.UUID
import io.github.iltotore.iron.constraint.any.Pure

trait PlanQuestions extends PairQuestions:

  def bundle: BundleEntities

  def localized: BundleEntities

  def inLocalized(u: UUID): Boolean

  def bundleUidOf(u: UUID): UUID

  def writesInitially(u: UUID): Boolean

  def merged(foreign: UUID): Boolean

  def merge(foreign: UUID, here: UUID, how: PlanMerge): Unit

  def labelTaken[A](
      kind: Bundle.Kind,
      rows: List[A],
      uid: A => UUID,
      label: A => PlanQuestions.LabelTakenLabel,
      owner: A => Option[UUID],
      what: PlanQuestions.LabelTakenWhat,
      options: List[MergeDecision.Kind],
      merge: (A, UUID) => Option[PlanMerge],
      detailOf: (A, UUID) => Option[IssueDetail]
  ): Unit

object PlanQuestions:
  type LabelTakenLabel = LabelTakenLabel.T
  object LabelTakenLabel extends Newtype[String, Pure]
  type LabelTakenWhat = LabelTakenWhat.T
  object LabelTakenWhat extends Newtype[String, Pure]

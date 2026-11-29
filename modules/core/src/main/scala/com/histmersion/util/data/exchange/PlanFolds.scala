package com.histmersion
package util.data.exchange

import com.histmersion.api.exchange.Bundle

import com.histmersion.api.exchange.{MergeDecision, MergeIssue, MergeTally}
import com.histmersion.domain.MergePlanner
import com.histmersion.util.data.exchange.BundleEntities

import java.util.UUID

trait PlanFolds:
  def input: MergePlanner.Input

  def localized: BundleEntities

  def fold(foreign: UUID, here: UUID, kind: Bundle.Kind): Unit

  def foldedTo(foreign: UUID): Option[UUID]

  def here(u: UUID): Boolean

  def toLocal(u: UUID): UUID

  def decisionIn(issue: MergeIssue.Id): Option[MergeDecision]

  def count(f: MergeTally => MergeTally): Unit

  def keepLocal(foreign: UUID): Unit

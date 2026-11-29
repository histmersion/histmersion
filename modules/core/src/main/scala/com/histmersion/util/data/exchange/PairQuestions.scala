package com.histmersion
package util.data.exchange

import com.histmersion.api.exchange.MergeDecision

import com.histmersion.api.exchange.MergeIssue
import com.histmersion.domain.MergePlanner

import java.util.UUID
import io.github.iltotore.iron.constraint.any.Pure

trait PairQuestions:
  def input: MergePlanner.Input

  def rightRev(u: UUID): BundlePlan.Ledger.ForeignRev

  def localRev(u: UUID): BundlePlan.Local.Rev

  def here(u: UUID): Boolean

  def toLocal(u: UUID): UUID

  def ask(issue: MergeIssue, importable: Set[MergeDecision.Kind]): Unit

  def info(line: PairQuestions.InfoLine): Unit

object PairQuestions:
  type InfoLine = InfoLine.T
  object InfoLine extends Newtype[String, Pure]

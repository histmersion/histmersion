package com.histmersion
package util.data.exchange

import com.histmersion.domain.MergePlanner
import com.histmersion.util.data.exchange.BundleEntities

import java.util.UUID
import io.github.iltotore.iron.constraint.any.Pure

trait PlanRelabels:

  def rows: List[MergePlanner.Row]

  def localized: BundleEntities

  def writesInitially(foreign: UUID): Boolean

  def info(line: PlanRelabels.InfoLine): Unit

  def relabelled(line: PlanRelabels.RelabelledLine): Unit

object PlanRelabels:
  type InfoLine = InfoLine.T
  object InfoLine extends Newtype[String, Pure]
  type RelabelledLine = RelabelledLine.T
  object RelabelledLine extends Newtype[String, Pure]

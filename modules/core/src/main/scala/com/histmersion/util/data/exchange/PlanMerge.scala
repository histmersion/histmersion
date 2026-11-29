package com.histmersion
package util.data.exchange

import java.util.UUID
import io.github.iltotore.iron.constraint.any.Pure

trait PlanMerge:

  def fold(foreign: UUID, here: UUID, folds: PlanFolds): Unit

  def info(label: PlanMerge.InfoLabel, bundleLabel: PlanMerge.InfoBundleLabel): PlanMerge.InfoText

object PlanMerge:
  type InfoText = InfoText.T
  object InfoText extends Newtype[String, Pure]
  type InfoLabel = InfoLabel.T
  object InfoLabel extends Newtype[String, Pure]
  type InfoBundleLabel = InfoBundleLabel.T
  object InfoBundleLabel extends Newtype[String, Pure]

package com.histmersion
package util.data.exchange

import com.histmersion.api.exchange.Bundle

import com.histmersion.domain.{MergePlanner, MergeSettings}
import com.histmersion.util.data.exchange.BundleEntities
import com.histmersion.util.data.DataOwner

import com.augustnagro.magnum.{DbCon, Frag}

trait MergeRules:
  def owner: DataOwner
  def kind: Bundle.Kind

  def ledgerLabel: Option[Frag] = None

  def referable: Boolean = false

  def planning: Option[PlanRules] = None

  def gather(
      bundle: BundleEntities,
      localized: BundleEntities,
      in: MergePlanner.Input,
      settings: MergeSettings
  )(using DbCon): MergePlanner.Input =
    in

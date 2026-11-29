package com.histmersion
package util.data

import com.histmersion.util.data.backup.BackupShare
import com.histmersion.util.data.checks.CheckRule
import com.histmersion.util.data.diagnostics.DataFigures
import com.histmersion.util.data.exchange.{CarriedKind, MergeRules}
import com.histmersion.util.data.maintenance.{CacheSpec, MaintenanceTask}
import com.histmersion.util.storage.Location
import com.augustnagro.magnum.DbCon
import com.histmersion.util.data.mirror.Mirror

trait DataContribution:
  def owner: DataOwner

  def tables: List[OwnedTable]

  def stores: List[Location] = Nil

  def backup: BackupShare = BackupShare.none

  def carried: List[CarriedKind] = Nil

  def mergeRules: List[MergeRules] = Nil

  def mirror: List[Mirror.Export] = Nil

  def caches: List[CacheSpec] = Nil

  def maintenance: List[MaintenanceTask] = Nil

  def checks: List[CheckRule] = Nil

  def figures(using DbCon): DataFigures

package com.histmersion
package util.data.storage

import kernel.Newtype
import util.data.diagnostics.DiagnosticsService

import io.github.iltotore.iron.constraint.any.Pure

final case class StorageBudgets(
    cache: StorageCache.Settings,
    tables: DiagnosticsService.Limit,
    lowFree: StorageBudgets.LowFree
) derives CanEqual

object StorageBudgets:
  type LowFree = LowFree.T
  object LowFree extends Newtype[Long, Pure]:
    def of(gigabytes: Gigabytes): LowFree = carry(Gigabytes.count(gigabytes).max(0L) * 1000L * 1000L * 1000L)

    type Gigabytes = Gigabytes.T
    object Gigabytes extends Newtype[Long, Pure]:
      private[storage] def count(gigabytes: Gigabytes): Long = unwrap(gigabytes)

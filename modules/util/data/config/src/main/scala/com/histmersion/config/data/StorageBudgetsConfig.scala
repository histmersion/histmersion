package com.histmersion
package config.data

import kernel.Newtype
import kernel.boundary.config.NewtypeConfig.given
import util.data.diagnostics.DiagnosticsService
import util.data.storage.{StorageBudgets, StorageCache}

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.github.iltotore.iron.constraint.any.Pure
import org.ekrich.config.Config

import java.time.Duration

final case class StorageBudgetsConfig(
    ttlSeconds: StorageBudgetsConfig.TtlSeconds,
    waitMillis: StorageBudgetsConfig.WaitMillis,
    topTables: DiagnosticsService.Limit,
    lowFreeGb: StorageBudgets.LowFree.Gigabytes
) derives ConfigReader:
  def budgets: StorageBudgets = StorageBudgets(
    cache = StorageCache.Settings(ttl = ttlSeconds.period, waiting = waitMillis.period),
    tables = topTables,
    lowFree = StorageBudgets.LowFree.of(lowFreeGb)
  )

object StorageBudgetsConfig:
  type TtlSeconds = TtlSeconds.T
  object TtlSeconds extends Newtype[Long, Pure]:
    extension (seconds: TtlSeconds) def period: Duration = Duration.ofSeconds(unwrap(seconds).max(0L))

  type WaitMillis = WaitMillis.T
  object WaitMillis extends Newtype[Long, Pure]:
    extension (millis: WaitMillis) def period: Duration = Duration.ofMillis(unwrap(millis).max(0L))

  final case class Block(storage: StorageBudgetsConfig) derives ConfigReader
  final case class Root(histmersion: Block) derives ConfigReader

  def read(config: Config): Either[ConfigDecodingError, StorageBudgets] =
    ConfigReader[Root].from(config.root).map(_.histmersion.storage.budgets)

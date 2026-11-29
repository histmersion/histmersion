package com.histmersion
package config

import com.histmersion.config.edit.SettingKey
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.UtilDatabase)
enum PgParameter(val key: SettingKey):
  case SharedBuffers extends PgParameter(SettingKey("histmersion.runtime.postgres.shared-buffers"))

  case EffectiveCacheSize extends PgParameter(SettingKey("histmersion.runtime.postgres.effective-cache-size"))

  case WorkMem extends PgParameter(SettingKey("histmersion.runtime.postgres.work-mem"))

  case MaintenanceWorkMem extends PgParameter(SettingKey("histmersion.runtime.postgres.maintenance-work-mem"))

  def name: String = productPrefix.replaceAll("([a-z])([A-Z])", "$1_$2").toLowerCase(java.util.Locale.ROOT)

  def auto(ram: ByteCount): PgBytes = this match
    case SharedBuffers =>
      PgBytes.share(ram, 16, PgBytes.megabytes(128), Some(PgBytes.megabytes(2048)))
    case EffectiveCacheSize => PgBytes.share(ram, 2, PgBytes.megabytes(512), None)
    case WorkMem            => PgBytes.megabytes(16)
    case MaintenanceWorkMem => PgBytes.share(ram, 32, PgBytes.megabytes(64), Some(PgBytes.megabytes(1024)))

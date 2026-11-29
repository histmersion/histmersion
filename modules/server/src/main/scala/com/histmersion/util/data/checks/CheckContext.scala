package com.histmersion
package util.data.checks

import com.histmersion.api.checks.Lint.FormatChecker
import com.histmersion.config.AppConfig
import javax.sql.DataSource
import com.histmersion.api.text.WikiLinks
import com.histmersion.util.time.Timer

final case class CheckContext(
    config: AppConfig,
    dataSource: DataSource,
    format: (WikiLinks.Occurrence.Target => Boolean) => FormatChecker,
    write: GuardedWrite,
    timer: Timer
)

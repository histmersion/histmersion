package com.histmersion.config.library

import com.histmersion.domain.library.acquisition.CoreQuota
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.github.iltotore.iron.constraint.numeric.{GreaterEqual, LessEqual}
import java.time.Duration
import org.ekrich.config.Config

final case class CoreBudgetConfig(
    perMinute: CoreBudgetConfig.Amount,
    dailyTokens: CoreBudgetConfig.Amount,
    searchDailyTokens: CoreBudgetConfig.Amount,
    lookupCost: CoreBudgetConfig.Amount,
    searchCost: CoreBudgetConfig.Amount,
    exhaustedPauseSeconds: CoreBudgetConfig.Seconds,
    maxWaitSeconds: CoreBudgetConfig.Seconds
) derives ConfigReader:
  def limits: CoreQuota.Limits = CoreQuota.Limits(
    perMinute = CoreQuota.Count.lift.carried(perMinute),
    dailyTokens = CoreQuota.Count.lift.carried(dailyTokens),
    searchDailyTokens = CoreQuota.Count.lift.carried(searchDailyTokens),
    lookupCost = CoreQuota.Count.lift.carried(lookupCost),
    searchCost = CoreQuota.Count.lift.carried(searchCost),
    exhaustedPause = exhaustedPauseSeconds.duration,
    maxWait = maxWaitSeconds.duration
  )

object CoreBudgetConfig:
  type Amount = Amount.T
  object Amount extends Newtype[Long, GreaterEqual[0L] & LessEqual[2147483647L]]

  type Seconds = Seconds.T
  object Seconds extends Newtype[Long, GreaterEqual[0L] & LessEqual[2147483647L]]:
    extension (seconds: Seconds) def duration: Duration = Duration.ofSeconds(unwrap(seconds))

  def settings(root: Config): Either[ConfigDecodingError, CoreBudgetConfig] =
    ConfigReader[CoreBudgetConfig].from(root.getValue("histmersion.acquire.core"))

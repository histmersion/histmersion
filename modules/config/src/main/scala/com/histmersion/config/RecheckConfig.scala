package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import RecheckConfig.{Failures, Kept}
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.LibraryAcquisition)
final case class RecheckConfig(
    enabled: RecheckConfig.Enabled,
    everyDays: Days,
    perDay: ItemCount,
    perPass: ItemCount,
    passMinutes: Minutes,
    sharePercent: Percent,
    retryHours: Hours,
    giveUpChecks: Failures,
    giveUpDays: Days,
    attemptsKept: Kept
) derives ConfigReader

object RecheckConfig:
  type Enabled = Enabled.T
  object Enabled extends Newtype[Boolean, Pure]
  type Failures = Failures.T
  object Failures extends Newtype[Int, Pure]
  type Kept = Kept.T
  object Kept extends Newtype[Int, Pure]

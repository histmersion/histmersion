package com.histmersion
package config.library

import domain.library.acquisition.{Attempt, Recheck}
import kernel.Newtype
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.github.iltotore.iron.constraint.numeric.{GreaterEqual, LessEqual}
import org.ekrich.config.Config

final case class RecheckConfig(
    perPass: RecheckConfig.Limit,
    perDay: RecheckConfig.Limit,
    attemptsKept: RecheckConfig.Kept
) derives ConfigReader:
  def settings: Recheck.Settings = Recheck.Settings(
    perPass = Recheck.Count.lift.carried(perPass),
    perDay = Recheck.Count.lift.carried(perDay),
    kept = Attempt.Kept.lift.carried(attemptsKept)
  )

object RecheckConfig:
  type Limit = Limit.T
  object Limit extends Newtype[Int, GreaterEqual[0] & LessEqual[2147483647]]
  type Kept = Kept.T
  object Kept extends Newtype[Int, GreaterEqual[1] & LessEqual[2147483647]]
  def read(root: Config): Either[ConfigDecodingError, RecheckConfig] =
    ConfigReader[RecheckConfig].from(root.getValue("histmersion.acquire.recheck"))

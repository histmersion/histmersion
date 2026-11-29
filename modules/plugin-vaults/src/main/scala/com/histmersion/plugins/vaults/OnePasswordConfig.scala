package com.histmersion
package plugins.vaults

import scala.annotation.tailrec
import com.histmersion.plugin.*
import com.histmersion.plugin.Plugin.Config.given
import hearth.kindlings.sconfigderivation.ConfigReader

import scala.concurrent.duration.*
import io.github.iltotore.iron.constraint.any.Pure

final case class OnePasswordConfig(
    cli: OnePasswordConfig.Cli,
    account: OnePasswordConfig.Account,
    serviceAccountToken: Option[Secret],
    timeoutSeconds: OnePasswordConfig.TimeoutSeconds
) derives ConfigReader

object OnePasswordConfig:
  type Cli = Cli.T
  object Cli extends Newtype[String, Pure]
  type Account = Account.T
  object Account extends Newtype[String, Pure]
  type TimeoutSeconds = TimeoutSeconds.T
  object TimeoutSeconds extends Newtype[Int, Pure]

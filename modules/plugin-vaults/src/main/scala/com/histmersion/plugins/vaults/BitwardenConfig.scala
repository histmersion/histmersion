package com.histmersion
package plugins.vaults

import scala.annotation.tailrec
import com.histmersion.plugin.*
import com.histmersion.plugin.Plugin.Config.given
import hearth.kindlings.sconfigderivation.ConfigReader

import scala.concurrent.duration.*
import io.github.iltotore.iron.constraint.any.Pure

final case class BitwardenConfig(
    cli: BitwardenConfig.Cli,
    session: Option[Secret],
    field: BitwardenConfig.Field,
    timeoutSeconds: BitwardenConfig.TimeoutSeconds
) derives ConfigReader

object BitwardenConfig:
  type Cli = Cli.T
  object Cli extends Newtype[String, Pure]
  type Field = Field.T
  object Field extends Newtype[String, Pure]
  type TimeoutSeconds = TimeoutSeconds.T
  object TimeoutSeconds extends Newtype[Int, Pure]

package com.histmersion
package config.library

import domain.library.acquisition.Acquiring
import kernel.Newtype
import kernel.boundary.config.NewtypeConfig.given

import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.github.iltotore.iron.constraint.any.Pure
import org.ekrich.config.Config

final case class AcquirePolicyConfig(
    allowUnauthorised: AcquirePolicyConfig.Switch
) derives ConfigReader:
  def policy: Acquiring.Policy =
    Acquiring.Policy(unauthorised = allowUnauthorised.allowance)

object AcquirePolicyConfig:
  type Switch = Switch.T
  object Switch extends Newtype[Boolean, Pure]:
    extension (switch: Switch)
      def allowance: Acquiring.Allowance =
        if unwrap(switch) then Acquiring.Allowance.Allowed else Acquiring.Allowance.Withheld

  final case class Root(histmersion: Block) derives ConfigReader

  final case class Block(acquire: AcquirePolicyConfig) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, AcquirePolicyConfig] =
    ConfigReader[Root].from(root.root).map(_.histmersion.acquire)

package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.Config)
final case class AuthConfig(
    apiKey: AuthConfig.ApiKey,
    trustedNetworks: List[AuthConfig.Network],
    authenticatedNetworks: List[AuthConfig.Network],
    refusedNetworks: List[AuthConfig.Network],
    proxyNetworks: List[AuthConfig.Network],
    trustedAs: AuthConfig.TrustedAs,
    hosts: List[AuthConfig.HostName],
    origins: List[AuthConfig.Origin]
) derives ConfigReader

object AuthConfig:
  type ApiKey = ApiKey.T
  object ApiKey extends Newtype[String, Pure]

  type Network = Network.T
  object Network extends Newtype[String, Pure]

  type TrustedAs = TrustedAs.T
  object TrustedAs extends Newtype[String, Pure]

  type HostName = HostName.T
  object HostName extends Newtype[String, Pure]

  type Origin = Origin.T
  object Origin extends Newtype[String, Pure]

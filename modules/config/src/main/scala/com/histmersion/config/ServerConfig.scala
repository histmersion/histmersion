package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure

import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.Config)
final case class ServerConfig(
    host: NonEmptyVector[ServerConfig.Host],
    port: ServerConfig.Port,
    publicUrl: ServerConfig.PublicUrl,
    requestTimeoutSeconds: ServerConfig.RequestTimeoutSeconds,
    shutdownGraceSeconds: ServerConfig.ShutdownGraceSeconds,
    sourceUrl: ServerConfig.SourceUrl,
    restartExitCode: ServerConfig.RestartExitCode = ServerConfig.RestartExitCode(75)
) derives ConfigReader

object ServerConfig:
  type Host = Host.T
  object Host extends Newtype[String, Pure]
  type Port = Port.T
  object Port extends Newtype[Int, Pure]
  type PublicUrl = PublicUrl.T
  object PublicUrl extends Newtype[String, Pure]
  type RequestTimeoutSeconds = RequestTimeoutSeconds.T
  object RequestTimeoutSeconds extends Newtype[Int, Pure]
  type ShutdownGraceSeconds = ShutdownGraceSeconds.T
  object ShutdownGraceSeconds extends Newtype[Int, Pure]
  type SourceUrl = SourceUrl.T
  object SourceUrl extends Newtype[String, Pure]
  type RestartExitCode = RestartExitCode.T
  object RestartExitCode extends Newtype[Int, Pure]

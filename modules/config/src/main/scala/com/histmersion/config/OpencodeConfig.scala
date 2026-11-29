package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.AutomationAgents)
final case class OpencodeConfig(
    command: OpencodeConfig.Command,
    timeoutSeconds: OpencodeConfig.TimeoutSeconds,
    chatgptLogin: OpencodeConfig.ChatgptLogin
) derives ConfigReader

object OpencodeConfig:
  type Command = Command.T
  object Command extends Newtype[String, Pure]
  type TimeoutSeconds = TimeoutSeconds.T
  object TimeoutSeconds extends Newtype[Int, Pure]
  type ChatgptLogin = ChatgptLogin.T
  object ChatgptLogin extends Newtype[Boolean, Pure]

package com.histmersion.config.settings

import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.github.iltotore.iron.constraint.any.Pure
import org.ekrich.config.Config

final case class McpConfig(resultMaxChars: McpConfig.ResultMaxChars, argumentsMaxChars: McpConfig.ArgumentsMaxChars)
    derives ConfigReader

object McpConfig:
  type ResultMaxChars = ResultMaxChars.T
  object ResultMaxChars extends Newtype[Int, Pure]

  type ArgumentsMaxChars = ArgumentsMaxChars.T
  object ArgumentsMaxChars extends Newtype[Int, Pure]

  final case class Block(mcp: McpConfig) derives ConfigReader

  final case class Root(histmersion: Block) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, McpConfig] =
    ConfigReader[Root].from(root.root).map(_.histmersion.mcp)

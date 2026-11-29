package com.histmersion
package util.mcp

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure

final case class McpConfig(resultMaxChars: McpConfig.ResultMaxChars, argumentsMaxChars: McpConfig.ArgumentsMaxChars)
    derives ConfigReader

object McpConfig:
  type ResultMaxChars = ResultMaxChars.T
  object ResultMaxChars extends Newtype[Int, Pure]:
    extension (most: ResultMaxChars)
      def fits(chars: Int): Boolean = most.value <= 0 || chars <= most.value

      def cut(text: String, readOn: String): String =
        if fits(text.length) then text
        else
          val room = math.max(1, most.value - 160 - readOn.length)
          val nl = text.lastIndexOf('\n', room)
          val at = if nl >= room / 2 then nl else room
          text.substring(0, at).stripTrailing + s"\n\n_…cut at $at of ${text.length} characters — ${readOn}_"

  type ArgumentsMaxChars = ArgumentsMaxChars.T
  object ArgumentsMaxChars extends Newtype[Int, Pure]:
    extension (most: ArgumentsMaxChars) def fits(chars: Int): Boolean = most.value <= 0 || chars <= most.value

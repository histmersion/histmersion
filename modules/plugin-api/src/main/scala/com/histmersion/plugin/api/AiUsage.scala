package com.histmersion
package plugin.api

import scala.language.experimental.safe

/** Tokens of one call. `input` counts every prompt token, cached ones included: `cacheRead` and `cacheWrite` are parts
  * of it. `reasoning` is the part of `output` the model spent thinking, where the upstream says. The host settles a
  * call's spending from these counts; a turn without usage is spending the host cannot count.
  */
final case class AiUsage(
    input: AiUsage.Tokens,
    output: AiUsage.Tokens,
    cacheRead: AiUsage.Tokens,
    cacheWrite: AiUsage.Tokens,
    reasoning: AiUsage.Tokens
) derives CanEqual

object AiUsage:
  type Tokens = Tokens.T
  object Tokens extends Plugin.Value[Long]

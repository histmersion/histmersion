package com.histmersion
package plugin.api

import scala.language.experimental.safe

/** Why the model stopped: it finished, it called tools, it reached the call's output limit, or another reason the
  * upstream gave (a content filter).
  */
enum AiStop derives CanEqual:
  case EndTurn, ToolUse, MaxTokens, Other

package com.histmersion
package plugin.api

import scala.language.experimental.safe

/** One finding of a provider's self-check: what was checked, how it stands, and a line saying what was found. A `Fail`
  * means a step on this provider would not run; a `Warn` that it runs, but not as the person may expect.
  */
final case class AiCheck(name: AiCheck.Name, level: AiCheck.Level, detail: AiCheck.Detail) derives CanEqual

object AiCheck:
  type Name = Name.T
  object Name extends Plugin.Value[String]

  type Detail = Detail.T
  object Detail extends Plugin.Value[String]

  enum Level derives CanEqual:
    case Ok, Warn, Fail

  /** Whether the self-check may ask the upstream (`Online`) or reads only its own settings (`Offline`). */
  enum Reach derives CanEqual:
    case Offline, Online

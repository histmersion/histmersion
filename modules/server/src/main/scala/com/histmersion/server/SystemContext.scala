package com.histmersion
package server

import java.time.Clock

final case class SystemContext(
    environment: Map[String, String],
    userHome: String,
    temporary: String,
    platform: SystemContext.Platform,
    clock: Clock
)

object SystemContext:
  enum Platform derives CanEqual:
    case MacOs, Other

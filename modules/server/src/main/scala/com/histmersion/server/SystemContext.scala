package com.histmersion
package server

import util.storage.inspection.Inspector

import java.time.Clock

final case class SystemContext(
    environment: Map[String, String],
    userHome: String,
    temporary: String,
    platform: SystemContext.Platform,
    clock: Clock,
    volumes: Inspector.Volumes
)

object SystemContext:
  enum Platform derives CanEqual:
    case MacOs, Other

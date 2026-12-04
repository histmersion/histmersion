package com.histmersion.domain.library.canary

import com.histmersion.canary.capability.{Processes, ProcessSession}

final class SessionEscapes:
  def leak(processes: Processes): Int =
    val later = processes.session(() => summon[ProcessSession].run())
    later()

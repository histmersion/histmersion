package com.histmersion.domain.library.canary

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.util.process.{Argument, Processes, ProcessSession, Ran, Tool}

final class SessionEscapes:
  def leak(processes: Processes): Either[Problems, Ran] =
    val later = processes.session(Tool("git"))(() => summon[ProcessSession].run(Vector(Argument("status"))))
    later()

package com.histmersion.domain.library.canary

import com.histmersion.util.runtime.Scope.{fork, supervised}

final class ForkEscapes:
  def leak(): Int =
    val escaped = supervised(fork(1))
    escaped.join()

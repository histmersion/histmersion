package com.histmersion.domain.library.canary

import com.histmersion.canary.capability.Concurrency.{fork, supervised}

final class ForkEscapes:
  def leak(): Int =
    val escaped = supervised(fork(1))
    escaped.join()

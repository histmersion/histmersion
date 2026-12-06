package com.histmersion.util.process.canary

import com.histmersion.util.runtime.Scope

object Forked:
  def read(): Array[Byte] = Scope.supervised {
    val reading = Scope.fork(new Array[Byte](1))
    reading.join()
  }

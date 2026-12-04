package com.histmersion.util.runtime.canary

final class Pause:
  def once(): Unit = Thread.sleep(1)

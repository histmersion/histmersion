package com.histmersion.plugins.fetchers

final class UnsafeGlobal:
  def read: Long = java.lang.System.nanoTime()

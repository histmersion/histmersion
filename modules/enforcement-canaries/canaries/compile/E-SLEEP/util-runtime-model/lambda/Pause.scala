package com.histmersion.util.runtime.canary

final class Pause:
  def each(pauses: List[Long]): Unit = pauses.foreach(pause => Thread.sleep(pause))

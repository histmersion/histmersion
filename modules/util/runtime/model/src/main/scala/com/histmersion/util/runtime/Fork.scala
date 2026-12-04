package com.histmersion.util.runtime

import ox.Fork as Running

final class Fork[A] private[runtime] (running: Running[A]):
  def join(): A = running.join()

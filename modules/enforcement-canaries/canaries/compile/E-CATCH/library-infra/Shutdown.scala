package com.histmersion.domain.library.canary

import scala.util.control.NonFatal

final class Shutdown:
  def attempt(work: () => Unit): Boolean =
    try
      work()
      true
    catch
      case NonFatal(_)  => false
      case _: Throwable => false

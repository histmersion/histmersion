package com.histmersion
package util.runtime

import java.util.concurrent.atomic.AtomicBoolean

object Shutdown:
  def releasing[A](release: => Unit)(work: => A): A =
    val released = AtomicBoolean(false)
    def once(): Unit = if released.compareAndSet(false, true) then release
    val hook = Thread(() => once(), "histmersion-shutdown")
    Runtime.getRuntime.addShutdownHook(hook)
    try work
    finally
      try
        val _ = Runtime.getRuntime.removeShutdownHook(hook)
      catch case _: IllegalStateException => ()
      once()

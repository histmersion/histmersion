package com.histmersion
package util.runtime

import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean

trait Shutdown:
  def releasing[A](release: => Unit)(work: => A): A

object Shutdown extends Shutdown:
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

  final class Signalled extends Shutdown:
    private val signalled = CountDownLatch(1)

    def signal(): Unit = signalled.countDown()

    def releasing[A](release: => Unit)(work: => A): A =
      val released = AtomicBoolean(false)
      def once(): Unit = if released.compareAndSet(false, true) then release
      val watcher = Thread(() => onSignal(once()), "histmersion-shutdown-signalled")
      watcher.start()
      try work
      finally
        if signalled.getCount > 0L then watcher.interrupt()
        watcher.join()
        once()

    private def onSignal(release: => Unit): Unit =
      val arrived =
        try
          signalled.await()
          true
        catch case _: InterruptedException => false
      if arrived then release

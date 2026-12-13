package com.histmersion
package util.runtime

import java.time.Duration
import java.util.concurrent.{CompletableFuture, TimeoutException, TimeUnit}

final class Signal[A]:
  private val result = CompletableFuture[A]()

  def complete(answer: A): Unit =
    val _ = result.complete(answer)

  def value: Option[A] = if result.isDone then Some(result.get()) else None

  def await(patience: Duration): Option[A] =
    try Some(result.get(patience.toNanos.max(0L), TimeUnit.NANOSECONDS))
    catch case _: TimeoutException => None

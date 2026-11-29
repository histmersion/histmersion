package com.histmersion
package util.jobs

import java.util.concurrent.atomic.AtomicBoolean

final class Carried[A](body: () => A, unpin: () => Unit):
  private val done = AtomicBoolean(false)
  def run(): A =
    try body()
    finally if done.compareAndSet(false, true) then unpin()
  def drop(): Unit = if done.compareAndSet(false, true) then unpin()

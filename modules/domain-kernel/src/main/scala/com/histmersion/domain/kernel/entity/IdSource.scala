package com.histmersion
package domain.kernel.entity

import java.time.Instant
import java.util.concurrent.atomic.AtomicLong

trait IdSource:
  def next[E](): Id[E]

object IdSource:
  def counting(at: Instant): IdSource = Counting(at, AtomicLong(0L))

  final private class Counting(at: Instant, drawn: AtomicLong) extends IdSource:
    def next[E](): Id[E] = Id.v7[E](at, Id.Random(high = 0L, low = drawn.incrementAndGet()))

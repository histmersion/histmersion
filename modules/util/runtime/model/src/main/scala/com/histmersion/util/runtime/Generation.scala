package com.histmersion.util.runtime

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import scala.caps.SharedCapability

final class Generation private[runtime] (scope: Scope, val number: Generation.Number) extends SharedCapability:
  def worker(name: Generation.Worker)(loop: Scope ?-> Unit): Unit =
    val _ = scope.started {
      Scope.supervised {
        Thread.currentThread().setName(Generation.Worker.threadName(name))
        loop
      }
    }

object Generation:
  def run[A](number: Number)(body: Generation ?-> A): A =
    Scope.supervised(body(using Generation(summon[Scope], number)))

  type Number = Number.T
  object Number extends Newtype[Long, Pure]:
    private[runtime] def first: Number = carry(0L)
    private[runtime] def after(number: Number): Number = carry(unwrap(number) + 1L)
    private[runtime] def atOrBefore(one: Number, other: Number): Boolean = unwrap(one) <= unwrap(other)

  type Worker = Worker.T
  object Worker extends Newtype[String, Pure]:
    private[runtime] def threadName(worker: Worker): String = s"histmersion-${unwrap(worker)}"

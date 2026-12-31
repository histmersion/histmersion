package com.histmersion
package util.runtime

import munit.FunSuite

import java.time.Duration
import java.util.concurrent.{CountDownLatch, TimeUnit}
import java.util.concurrent.atomic.AtomicReference

final class BudgetSuite extends FunSuite:
  private val ample = Budget(Duration.ofSeconds(20L), Generation.Worker("budget-probe"))

  private val short = Budget(Duration.ofMillis(200L), Generation.Worker("budget-probe"))

  test("work done within its budget is kept, done on the budget's named thread"):
    assertEquals(ample.spend(Thread.currentThread().getName), Budget.Outcome.Kept("histmersion-budget-probe"))

  test("work past its budget is abandoned and interrupted"):
    val never = CountDownLatch(1)
    val interrupted = CountDownLatch(1)
    val outcome = short.spend {
      try never.await()
      catch case _: InterruptedException => interrupted.countDown()
    }
    assertEquals(outcome, Budget.Outcome.Overran)
    assert(interrupted.await(10, TimeUnit.SECONDS), "the overrunning work was not interrupted")

  test("a failure of the work is thrown to the caller as it was"):
    val failure = IllegalStateException("probe failed")
    assertEquals(intercept[IllegalStateException](ample.spend(throw failure)), failure)
    val unlinked = NoClassDefFoundError("com/zq/Gone")
    val rethrown =
      try Right(ample.spend(throw unlinked))
      catch case BudgetSuite.Unlinked(linkage) => Left(linkage)
    assertEquals(rethrown, Left(unlinked))

  test("work ended by a fatal error answers nothing"):
    val seen = AtomicReference[Option[Throwable]](None)
    val outcome = ample.spend {
      Thread.currentThread().setUncaughtExceptionHandler((_, failure) => seen.set(Some(failure)))
      throw InterruptedException("probe ended")
    }
    assertEquals(outcome, Budget.Outcome.Lost)
    assertEquals(seen.get().map(_.getMessage), Some("probe ended"))

object BudgetSuite:
  object Unlinked:
    def unapply(failure: Throwable): Option[LinkageError] = failure match
      case linkage: LinkageError => Some(linkage)
      case _                     => None

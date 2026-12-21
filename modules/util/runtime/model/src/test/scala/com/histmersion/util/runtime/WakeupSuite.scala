package com.histmersion
package util.runtime

import munit.FunSuite

import java.time.Duration

final class WakeupSuite extends FunSuite:
  test("a signal arriving before the wait is retained, and later signals wake a waiting fork"):
    val wakeup = Wakeup()
    wakeup.signal()
    Scope.supervised {
      val first = Scope.fork(wakeup.await(Duration.ofSeconds(30)))
      first.join()
      val entered = Signal[Unit]()
      val second = Scope.fork {
        entered.complete(())
        wakeup.await(Duration.ofSeconds(30))
      }
      assert(entered.await(Duration.ofSeconds(2)).isDefined)
      wakeup.signal()
      second.join()
    }

  test("a zero wait consumes any pending signal without blocking"):
    val wakeup = Wakeup()
    wakeup.await(Duration.ZERO)
    wakeup.signal()
    wakeup.await(Duration.ZERO)
    wakeup.await(Duration.ZERO)

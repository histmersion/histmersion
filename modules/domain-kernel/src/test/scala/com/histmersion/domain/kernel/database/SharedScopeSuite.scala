package com.histmersion
package domain.kernel.database

import munit.FunSuite

final class SharedScopeSuite extends FunSuite:
  test("a thread is inside a shared scope only while its work runs"):
    assertEquals(SharedScope.isEntered, false)
    assertEquals(SharedScope.entered(SharedScope.isEntered), true)
    assertEquals(SharedScope.isEntered, false)

  test("leaving an inner scope keeps the outer one entered"):
    val seen = SharedScope.entered {
      val inner = SharedScope.entered(SharedScope.isEntered)
      (inner, SharedScope.isEntered)
    }
    assertEquals(seen, (true, true))
    assertEquals(SharedScope.isEntered, false)

  test("a scope ends when its work throws"):
    val _ = intercept[IllegalArgumentException] {
      SharedScope.entered(throw IllegalArgumentException("scope exit"))
    }
    assertEquals(SharedScope.isEntered, false)

  test("a fork is refused inside a shared scope and allowed outside it"):
    val refused = intercept[IllegalStateException](SharedScope.entered(SharedScope.refuseFork()))
    assertEquals(refused.getMessage, "a fork cannot run inside a shared transaction")
    SharedScope.refuseFork()

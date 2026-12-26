package com.histmersion
package util.runtime

import munit.FunSuite

import java.util.concurrent.atomic.AtomicReference

final class ShutdownSuite extends FunSuite:
  test("the release runs once, after the work, and the work's answer is returned"):
    val order: AtomicReference[Vector[String]] = AtomicReference(Vector.empty)
    val answer = Shutdown.releasing { val _ = order.updateAndGet(_ :+ "released") } {
      val _ = order.updateAndGet(_ :+ "worked")
      42
    }
    assertEquals(answer, 42)
    assertEquals(order.get(), Vector("worked", "released"))

  test("the release runs once when the work throws, and the failure is kept"):
    val released: AtomicReference[Int] = AtomicReference(0)
    val failed = intercept[IllegalStateException] {
      Shutdown.releasing { val _ = released.updateAndGet(_ + 1) } {
        throw IllegalStateException("work failed")
      }
    }
    assertEquals(failed.getMessage, "work failed")
    assertEquals(released.get(), 1)

package com.histmersion
package util.runtime

import munit.FunSuite

import java.time.Duration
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

  test("the JVM's shutdown is a Shutdown whose release runs once after the work"):
    val shutdown: Shutdown = Shutdown
    val released: AtomicReference[Int] = AtomicReference(0)
    assertEquals(shutdown.releasing { val _ = released.updateAndGet(_ + 1) }("answer"), "answer")
    assertEquals(released.get(), 1)

  test("a signalled shutdown runs the release while the work still runs, and only once"):
    val shutdown = Shutdown.Signalled()
    val released: AtomicReference[Int] = AtomicReference(0)
    val releasing = Signal[Int]()
    val answer = shutdown.releasing(releasing.complete(released.updateAndGet(_ + 1))) {
      shutdown.signal()
      releasing.await(Duration.ofSeconds(5L))
    }
    assertEquals(answer, Some(1))
    assertEquals(released.get(), 1)

  test("an unsignalled shutdown releases only after the work"):
    val shutdown = Shutdown.Signalled()
    val order: AtomicReference[Vector[String]] = AtomicReference(Vector.empty)
    shutdown.releasing { val _ = order.updateAndGet(_ :+ "released") } {
      val _ = order.updateAndGet(_ :+ "worked")
    }
    assertEquals(order.get(), Vector("worked", "released"))

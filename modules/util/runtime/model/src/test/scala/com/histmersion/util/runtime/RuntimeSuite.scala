package com.histmersion
package util.runtime

import domain.kernel.database.SharedScope

import munit.FunSuite

import java.time.Duration
import java.util.concurrent.{CountDownLatch, TimeUnit}
import java.util.concurrent.atomic.AtomicReference

import scala.caps.SharedCapability

final class RuntimeSuite extends FunSuite:
  final private class Resource extends SharedCapability:
    def read: Int = 42

  test("a scope and a library callback may capture the resource they explicitly name"):
    val resource = Resource()
    val read = Scope.supervisedWith(resource) {
      summon[Scope].lendingWith(resource)(resource.read)
    }
    assertEquals(read, 42)

  test("a fork runs beside its parent and is joined inside its scope"):
    assertEquals(Scope.supervised(Scope.fork(21 * 2).join()), 42)

  test("a tick repeats after every period until its scope ends"):
    val ticked = CountDownLatch(3)
    Scope.supervised {
      Scope.every(Duration.ofMillis(1L))(ticked.countDown())
      assert(ticked.await(10, TimeUnit.SECONDS), "the tick did not repeat")
    }

  test("a fork and a tick are refused inside a shared transaction scope"):
    Scope.supervised {
      val forked = intercept[IllegalStateException](SharedScope.entered(Scope.fork(1).join()))
      assertEquals(forked.getMessage, "a fork cannot run inside a shared transaction")
      val _ = intercept[IllegalStateException](SharedScope.entered(Scope.every(Duration.ofMillis(1L))(())))
      assertEquals(Scope.fork(1).join(), 1)
    }

  test("a fork outside a scope does not compile"):
    assert(compileErrors("Scope.fork(1)").nonEmpty)

  test("a transaction is never used from a fork"):
    val errors = compileErrors(
      "(db: com.histmersion.domain.kernel.database.Transactor) => db.read(Scope.supervised(Scope.fork(1).join()))"
    )
    assert(errors.nonEmpty, errors)

  test("a worker runs on a named thread and stops with its generation"):
    val started = CountDownLatch(1)
    val name = AtomicReference[String]("")
    val ended = AtomicReference[String]("running")
    val stopped = CountDownLatch(1)
    Generation.run(Generation.Number(1L)) {
      summon[Generation].worker(Generation.Worker("probe")) {
        try
          name.set(Thread.currentThread().getName)
          started.countDown()
          stopped.await()
        finally ended.set("ended")
      }
      assert(started.await(10, TimeUnit.SECONDS), "the worker never started")
    }
    assertEquals(name.get(), "histmersion-probe")
    assertEquals(ended.get(), "ended")

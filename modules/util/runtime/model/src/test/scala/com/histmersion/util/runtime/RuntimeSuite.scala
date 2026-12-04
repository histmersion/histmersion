package com.histmersion.util.runtime

import java.util.concurrent.{CountDownLatch, TimeUnit}
import java.util.concurrent.atomic.AtomicReference
import munit.FunSuite

final class RuntimeSuite extends FunSuite:
  test("a fork runs beside its parent and is joined inside its scope"):
    assertEquals(Scope.supervised(Scope.fork(21 * 2).join()), 42)

  test("a tick repeats after every period until its scope ends"):
    val ticked = CountDownLatch(3)
    Scope.supervised {
      Scope.every(java.time.Duration.ofMillis(1L))(ticked.countDown())
      assert(ticked.await(10, TimeUnit.SECONDS), "the tick did not repeat")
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

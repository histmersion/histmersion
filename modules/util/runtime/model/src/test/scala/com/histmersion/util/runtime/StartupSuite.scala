package com.histmersion
package util.runtime

import munit.FunSuite

import java.time.Duration
import java.util.concurrent.atomic.AtomicReference

final class StartupSuite extends FunSuite:
  test("JDK tzdb resolves winter, summer and a non-hour offset"):
    assertEquals(Startup.timeZones, Right(()))

  test("configuration runs eagerly on main and refuses workers and virtual threads"):
    val result = AtomicReference("")
    val main = Thread.ofPlatform().name("main").start(() => Startup.onMain(result.set("loaded")))
    assert(main.join(Duration.ofSeconds(10L)))
    assertEquals(result.get(), "loaded")
    val worker = Thread
      .ofPlatform()
      .name("worker")
      .start(() =>
        try Startup.onMain(result.set("wrong"))
        catch case _: IllegalStateException => result.set("worker refused")
      )
    assert(worker.join(Duration.ofSeconds(10L)))
    assertEquals(result.get(), "worker refused")
    val virtual = Thread
      .ofVirtual()
      .name("main")
      .start(() =>
        try Startup.onMain(result.set("wrong"))
        catch case _: IllegalStateException => result.set("virtual refused")
      )
    assert(virtual.join(Duration.ofSeconds(10L)))
    assertEquals(result.get(), "virtual refused")

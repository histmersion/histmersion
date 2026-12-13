package com.histmersion
package util.runtime

import munit.FunSuite

import java.time.Duration

final class SignalSuite extends FunSuite:
  test("a pending signal can be inspected without waiting or sleeping"):
    val signal = Signal[String]()
    assertEquals(signal.value, None)
    assertEquals(signal.await(Duration.ZERO), None)
    assertEquals(signal.await(Duration.ofNanos(-1L)), None)

  test("completion is visible immediately and cannot be replaced"):
    val signal = Signal[String]()
    signal.complete("first")
    signal.complete("second")
    assertEquals(signal.value, Some("first"))
    assertEquals(signal.await(Duration.ZERO), Some("first"))

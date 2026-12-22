package com.histmersion
package server

import munit.FunSuite

final class NativeRunCheckSuite extends FunSuite:
  test("the server self-check runs a scripted checkpoint through pause, resume, replay and the dry-write gate"):
    val bundled = Serving.Bundled.read(classOf[Composition].getClassLoader)
    assertEquals(Serving.selfCheck(bundled, TestComposition.clock), ServerExit.Stopped)

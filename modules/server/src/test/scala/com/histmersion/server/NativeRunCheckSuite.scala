package com.histmersion
package server

import io.netty.buffer.UnpooledByteBufAllocator
import munit.FunSuite

final class NativeRunCheckSuite extends FunSuite:
  test("the server self-check runs a real scripted CLI through pause, resume, replay and the dry-write gate"):
    val bundled = Serving.Bundled.read(classOf[Composition].getClassLoader)
    assertEquals(
      Serving.selfCheck(bundled, UnpooledByteBufAllocator.DEFAULT, TestComposition.clock),
      ServerExit.Stopped
    )

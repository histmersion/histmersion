package com.histmersion
package server

import munit.FunSuite

final class BundledStampSuite extends FunSuite:
  test("the server answers unknown when the class path carries no stamp"):
    val bundled = Bundled.read(getClass.getClassLoader)
    assertEquals(bundled.commit, None)
    assertEquals(bundled.commitDate, None)

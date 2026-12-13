package com.histmersion
package util.storage

import munit.FunSuite

import java.io.File

final class RootSuite extends FunSuite:
  test("an empty configured directory is absent; a specified path is preserved"):
    assertEquals(Root("").specified, None)
    assertEquals(Root("  ").specified, None)
    assertEquals(Root("somewhere").specified, Some(Root("somewhere")))

  test("search paths preserve precedence and omit empty entries"):
    val separator = File.pathSeparator
    assertEquals(Root.searchPath(None), Vector.empty)
    assertEquals(Root.searchPath(Some("")), Vector.empty)
    assertEquals(
      Root.searchPath(Some(s"first$separator${separator}second$separator")),
      Vector(Root("first"), Root("second"))
    )

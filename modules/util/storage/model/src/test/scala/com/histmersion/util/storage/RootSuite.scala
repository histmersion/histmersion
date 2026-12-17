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

  test("a requested folder is confined to the root: relative or absolute inside it, never outside"):
    val root = Root("/corpus/wiki")
    assertEquals(root.confined(Root("")), Some(Key.Root))
    assertEquals(root.confined(Root("sources")), Some(Key("sources")))
    assertEquals(root.confined(Root("sources/../sources/")), Some(Key("sources")))
    assertEquals(root.confined(Root("/corpus/wiki/sources")), Some(Key("sources")))
    assertEquals(root.confined(Root("/corpus/wiki")), Some(Key.Root))
    assertEquals(root.confined(Root("../other")), None)
    assertEquals(root.confined(Root("/corpus/wikis")), None)
    assertEquals(root.confined(Root("/elsewhere")), None)
    assertEquals(root.confined(Root("bad\u0000name")), None)

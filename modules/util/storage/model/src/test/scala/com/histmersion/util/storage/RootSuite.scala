package com.histmersion
package util.storage

import munit.FunSuite

import java.io.File

final class RootSuite extends FunSuite:
  test("an empty configured directory is absent; a specified path is preserved"):
    assertEquals(Root("").specified, None)
    assertEquals(Root("  ").specified, None)
    assertEquals(Root("somewhere").specified, Some(Root("somewhere")))

  test("a configured folder that starts with ~ is expanded at the home, as a plugin's folder setting is"):
    val home = Root("/Users/someone")
    assertEquals(Root("~").expandedAt(home), home)
    assertEquals(Root("~/.codex").expandedAt(home), Root("/Users/someone/.codex"))
    assertEquals(Root("~/agents/codex/home").expandedAt(home), Root("/Users/someone/agents/codex/home"))
    assertEquals(Root("~other/.codex").expandedAt(home), Root("~other/.codex"))
    assertEquals(Root("/srv/codex").expandedAt(home), Root("/srv/codex"))
    assertEquals(Root("").expandedAt(home), Root(""))

  test("search paths preserve precedence and omit empty entries"):
    val separator = File.pathSeparator
    assertEquals(Root.searchPath(None), Vector.empty)
    assertEquals(Root.searchPath(Some("")), Vector.empty)
    assertEquals(
      Root.searchPath(Some(s"first$separator${separator}second$separator")),
      Vector(Root("first"), Root("second"))
    )

  test("foreign files retain their URI and safe name through storage paths"):
    val file = File("repository with spaces", "plugin.jar")
    val root = Root.fromFile(file)
    assertEquals(root.uri, file.toURI)
    assertEquals(root.fileName, Some(Key("plugin.jar")))
    assertEquals((root.parent / Key("plugin.jar")).uri, root.uri)
    assertEquals(Root("/").fileName, None)
    assertEquals(Root("bad\\name.jar").fileName, None)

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

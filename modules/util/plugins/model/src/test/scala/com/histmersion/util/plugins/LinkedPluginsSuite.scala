package com.histmersion
package util.plugins

import munit.FunSuite

final class LinkedPluginsSuite extends FunSuite:
  private val oabooks = LinkedPlugins.Jar(
    LinkedPlugins.File("oabooks-0.5.0.jar"),
    LinkedPlugins.Sha256("1111111111111111111111111111111111111111111111111111111111111111"),
    Vector(LinkedPlugins.Id("oabooks"))
  )
  private val scadu = LinkedPlugins.Jar(
    LinkedPlugins.File("scadu-0.5.0.jar"),
    LinkedPlugins.Sha256("2222222222222222222222222222222222222222222222222222222222222222"),
    Vector(LinkedPlugins.Id("scadu-b"), LinkedPlugins.Id("scadu-a"), LinkedPlugins.Id("scadu-b"))
  )
  private val hello = LinkedPlugins.Jar(
    LinkedPlugins.File("hello-0.1.0.jar"),
    LinkedPlugins.Sha256("3333333333333333333333333333333333333333333333333333333333333333"),
    Vector.empty
  )
  private val xml = LinkedPlugins.Dependency(
    LinkedPlugins.File("org.example-xml_3-2.4.0.jar"),
    LinkedPlugins.Sha256("4444444444444444444444444444444444444444444444444444444444444444")
  )
  private val json = LinkedPlugins.Dependency(
    LinkedPlugins.File("com.example-json_3-1.0.0.jar"),
    LinkedPlugins.Sha256("5555555555555555555555555555555555555555555555555555555555555555")
  )

  private def recorded(jars: Vector[LinkedPlugins.Jar], dependencies: Vector[LinkedPlugins.Dependency]) =
    LinkedPlugins.Recorded(
      LinkedPlugins.SpiVersion(26),
      LinkedPlugins.Mode.Native,
      jars,
      dependencies,
      Some(LinkedPlugins.Kit("0.9.0")),
      Some(LinkedPlugins.LinkedAt("2026-12-29T10:00:00Z"))
    )

  test("the digest of no jar is the SHA-256 of nothing, the stock binary's digest"):
    assertEquals(
      LinkedPlugins.Digest.of(Vector.empty),
      LinkedPlugins.Digest("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855")
    )

  test("the digest is the SHA-256 of one 'file sha256' line per jar, sorted by file"):
    assertEquals(
      LinkedPlugins.Digest.of(Vector(oabooks)),
      LinkedPlugins.Digest("f74c62db9467a0af0c66b5a347c61dfc74cf2ac01feffcac115e6d846ad50429")
    )

  test("the digest does not depend on the order the jars are listed in"):
    val jars = Vector(oabooks, scadu, hello)
    val expected = LinkedPlugins.Digest.of(jars)
    jars.permutations.foreach(order => assertEquals(LinkedPlugins.Digest.of(order), expected))

  test("the digest changes when a jar's content, name or presence changes"):
    val base = LinkedPlugins.Digest.of(Vector(oabooks, scadu))
    val changed = Vector(
      Vector(oabooks, LinkedPlugins.Jar(scadu.file, oabooks.sha256, scadu.plugins)),
      Vector(oabooks, LinkedPlugins.Jar(LinkedPlugins.File("scadu-0.5.1.jar"), scadu.sha256, scadu.plugins)),
      Vector(oabooks),
      Vector(oabooks, scadu, hello)
    )
    changed.foreach(jars => assertNotEquals(LinkedPlugins.Digest.of(jars), base))

  test("what a jar provides does not change the digest"):
    assertEquals(
      LinkedPlugins.Digest.of(Vector(LinkedPlugins.Jar(oabooks.file, oabooks.sha256, Vector.empty))),
      LinkedPlugins.Digest.of(Vector(oabooks))
    )

  test("a linked set lists its jars and dependencies by file name, and each jar's plugins once, sorted"):
    val linked = LinkedPlugins.of(recorded(Vector(scadu, oabooks, hello), Vector(xml, json)))
    assertEquals(linked.jars.map(_.file), Vector(hello.file, oabooks.file, scadu.file))
    assertEquals(linked.dependencies, Vector(json, xml))
    assertEquals(
      linked.jars.map(_.plugins),
      Vector(
        Vector.empty,
        Vector(LinkedPlugins.Id("oabooks")),
        Vector(LinkedPlugins.Id("scadu-a"), LinkedPlugins.Id("scadu-b"))
      )
    )
    assertEquals(linked.digest, LinkedPlugins.Digest.of(Vector(scadu, oabooks, hello)))

  test("assembling is independent of the record's order and idempotent"):
    val jars = Vector(scadu, oabooks, hello)
    val dependencies = Vector(xml, json)
    val expected = LinkedPlugins.of(recorded(jars, dependencies))
    jars.permutations.foreach(order =>
      dependencies.permutations.foreach(listed => assertEquals(LinkedPlugins.of(recorded(order, listed)), expected))
    )
    assertEquals(LinkedPlugins.of(recorded(expected.jars, expected.dependencies)), expected)

  test("the mode, SPI generation, kit and link time are carried as recorded"):
    val linked = LinkedPlugins.of(recorded(Vector(oabooks), Vector.empty))
    assertEquals(linked.mode, LinkedPlugins.Mode.Native)
    assertEquals(linked.spiVersion, LinkedPlugins.SpiVersion(26))
    assertEquals(linked.kit, Some(LinkedPlugins.Kit("0.9.0")))
    assertEquals(linked.linkedAt, Some(LinkedPlugins.LinkedAt("2026-12-29T10:00:00Z")))

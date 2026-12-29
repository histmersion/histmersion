package com.histmersion
package util.plugins

import munit.FunSuite

abstract class RelinkRecordContract extends FunSuite:
  def recording(recorded: Option[LinkedPlugins.Recorded]): RelinkRecord

  private val oabooks = LinkedPlugins.Jar(
    LinkedPlugins.File("oabooks-0.5.0.jar"),
    LinkedPlugins.Sha256("1111111111111111111111111111111111111111111111111111111111111111"),
    Vector(LinkedPlugins.Id("oabooks"))
  )
  private val scadu = LinkedPlugins.Jar(
    LinkedPlugins.File("scadu-0.5.0.jar"),
    LinkedPlugins.Sha256("2222222222222222222222222222222222222222222222222222222222222222"),
    Vector(LinkedPlugins.Id("scadu"))
  )
  private val xml = LinkedPlugins.Dependency(
    LinkedPlugins.File("org.example-xml_3-2.4.0.jar"),
    LinkedPlugins.Sha256("4444444444444444444444444444444444444444444444444444444444444444")
  )

  private val relinked = LinkedPlugins.Recorded(
    LinkedPlugins.SpiVersion(26),
    LinkedPlugins.Mode.Jvm,
    Vector(scadu, oabooks),
    Vector(xml),
    Some(LinkedPlugins.Kit("0.9.0")),
    Some(LinkedPlugins.LinkedAt("2026-12-29T10:00:00Z"))
  )

  private val stock = LinkedPlugins.Recorded(
    LinkedPlugins.SpiVersion(26),
    LinkedPlugins.Mode.Native,
    Vector.empty,
    Vector.empty,
    None,
    None
  )

  test("no record means no linked set"):
    assertEquals(recording(None).linked(), Right(None))

  test("a relinked set reads back sorted, with the digest of its jars"):
    assertEquals(recording(Some(relinked)).linked(), Right(Some(LinkedPlugins.of(relinked))))

  test("the bundle's own record is the first-party set"):
    assertEquals(
      recording(Some(stock)).linked().map(_.map(set => (set.jars, set.digest, set.mode))),
      Right(Some((Vector.empty, LinkedPlugins.Digest.of(Vector.empty), LinkedPlugins.Mode.Native)))
    )

  test("reading twice answers the same"):
    val record = recording(Some(relinked))
    assertEquals(record.linked(), record.linked())

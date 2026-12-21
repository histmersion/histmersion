package com.histmersion
package util.storage

import munit.FunSuite

import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicBoolean

final class ResourceFilesSuite extends FunSuite:
  test("a classpath resource is read through storage and its stream is closed"):
    val closed = AtomicBoolean(false)
    val loader = new ClassLoader(null):
      override def getResourceAsStream(name: String): java.io.InputStream =
        new ByteArrayInputStream("read".getBytes("UTF-8")):
          override def close(): Unit = closed.set(true)
    assertEquals(Files.resource(Location.Install, loader, Key("resource")).map(_.text), Right("read"))
    assert(closed.get())

  test("a missing classpath resource returns a storage problem"):
    val result = Files.resource(Location.Install, new ClassLoader(null) {}, Key("missing"))
    assertEquals(
      result.left.toOption.map(_.toVector),
      Some(Vector(StorageProblem.Missing(Location.Install, Key("missing"))))
    )

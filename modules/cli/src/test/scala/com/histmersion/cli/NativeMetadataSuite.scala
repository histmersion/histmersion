package com.histmersion
package cli

import scala.jdk.CollectionConverters.*

class NativeMetadataSuite extends munit.FunSuite:

  private val legacy = List(
    "jni-config.json",
    "predefined-classes-config.json",
    "proxy-config.json",
    "reflect-config.json",
    "resource-config.json",
    "serialization-config.json"
  )

  private def onClasspath(name: String): List[String] =
    getClass.getClassLoader.getResources(s"META-INF/native-image/$name").asScala.map(_.toString).toList

  test("reachability-metadata.json is present"):
    assert(onClasspath("reachability-metadata.json").nonEmpty)

  test("no legacy split metadata beside it"):
    assertEquals(legacy.flatMap(onClasspath), Nil)

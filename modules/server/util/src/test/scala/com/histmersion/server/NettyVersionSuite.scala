package com.histmersion
package server

import io.netty.util.Version
import munit.FunSuite

import scala.jdk.CollectionConverters.*

final class NettyVersionSuite extends FunSuite:
  private val fixed: Vector[Int] = Vector(4, 2, 21)

  private def numbers(version: String): Vector[Int] =
    version.split("[.-]").toVector.takeWhile(_.forall(_.isDigit)).filter(_.nonEmpty).map(_.toInt)

  private def carriesFixes(version: String): Boolean =
    numbers(version)
      .zipAll(fixed, 0, 0)
      .find((found, wanted) => found != wanted)
      .forall((found, wanted) => found > wanted)

  test("the version comparison reads netty's spelling and orders patches numerically"):
    assertEquals(numbers("4.2.21.Final"), Vector(4, 2, 21))
    assert(carriesFixes("4.2.21.Final"))
    assert(carriesFixes("4.2.100.Final"))
    assert(carriesFixes("4.3.0.Final"))
    assert(!carriesFixes("4.2.19.Final"))
    assert(!carriesFixes("4.1.120.Final"))

  test("every netty module on the server's class path is 4.2.21 or later, the release with the buffer fixes"):
    val modules = Version.identify().asScala.toVector.map((name, version) => name -> version.artifactVersion())
    assert(modules.exists((name, _) => name == "netty-buffer"), modules.toString)
    modules.foreach((name, version) => assert(carriesFixes(version), s"$name $version"))

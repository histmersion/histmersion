package com.histmersion
package plugin.api

import munit.FunSuite

import scala.io.Source

final class UriSuite extends FunSuite:
  private def cases: Vector[String] =
    val source = Source.fromResource("uri/cases.txt")
    try source.getLines().toVector
    finally source.close()

  test("parse and resolve normalized URI references without exposing JDK types"):
    val entries = cases
    val base = Uri.parse(entries(0)).get
    assertEquals(base.scheme, Some("https"))
    assertEquals(base.host, Some("Example.org"))
    assertEquals(base.userInfo, None)
    assertEquals(base.resolve(Uri.parse(entries(1)).get).ascii, entries(2))
    assertEquals(Uri.parse(entries(3)).flatMap(_.userInfo), Some("name:secret"))

  test("invalid syntax is refused while relative references remain available"):
    assertEquals(Uri.parse("["), None)
    assertEquals(Uri.parse("a path"), None)
    assertEquals(Uri.parse(" /paper.pdf ").map(_.ascii), Some("/paper.pdf"))

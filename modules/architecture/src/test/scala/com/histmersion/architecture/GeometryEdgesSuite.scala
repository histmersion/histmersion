package com.histmersion
package architecture

import munit.FunSuite

import scala.io.Source

final class GeometryEdgesSuite extends FunSuite:
  test("only the catalogue and media infra encode binary geometry through the geometry boundary"):
    val source = Source.fromResource("histmersion/project-edges.tsv")
    val encoders = try
      source
        .getLines()
        .toVector
        .map(_.split("\t").toVector)
        .collect { case Vector(part, _, "compile", "boundary-geometry") =>
          part
        }
        .toSet
    finally source.close()
    assertEquals(encoders, Set("catalogue-infra", "media-infra"))

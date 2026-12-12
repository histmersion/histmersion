package com.histmersion
package architecture

import munit.FunSuite

import scala.io.Source

final class RasterEdgesSuite extends FunSuite:
  test("only the basemap, catalogue and media infra encode binary formats through the raster boundary"):
    val source = Source.fromResource("histmersion/project-edges.tsv")
    val encoders = try
      source
        .getLines()
        .toVector
        .map(_.split("\t").toVector)
        .collect { case Vector(part, _, "compile", "boundary-raster") =>
          part
        }
        .toSet
    finally source.close()
    assertEquals(encoders, Set("util-basemap-infra", "catalogue-infra", "media-infra"))

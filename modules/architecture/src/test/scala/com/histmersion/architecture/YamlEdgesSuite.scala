package com.histmersion
package architecture

import munit.FunSuite

import scala.io.Source

final class YamlEdgesSuite extends FunSuite:
  test(
    "only library, research, data and automation infra and the CLI's local note preparation use the YAML boundary"
  ):
    val source = Source.fromResource("histmersion/project-edges.tsv")
    val writers = try
      source
        .getLines()
        .toVector
        .map(_.split("\t").toVector)
        .collect { case Vector(part, _, "compile", "boundary-yaml") =>
          part
        }
        .toSet
    finally source.close()
    assertEquals(writers, Set("library-infra", "research-infra", "util-data-infra", "automation-infra", "cli"))

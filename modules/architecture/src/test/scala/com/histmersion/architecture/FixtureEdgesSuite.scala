package com.histmersion
package architecture

import munit.FunSuite

import scala.io.Source

final class FixtureEdgesSuite extends FunSuite:
  test("only the plugin testkit's and the server's tests see a plugin fixture, each its own one"):
    val source = Source.fromResource("histmersion/project-edges.tsv")
    val edges = try
      source
        .getLines()
        .toVector
        .map(_.split("\t").toVector)
        .collect {
          case Vector(part, _, "test", fixture) if fixture.startsWith("plugin-fixtures-") =>
            part -> fixture
        }
        .toSet
    finally source.close()
    assertEquals(
      edges,
      Set("plugin-testkit" -> "plugin-fixtures-testkit-probe", "server" -> "plugin-fixtures-media-trace")
    )

  test("no main or runtime edge reaches a plugin fixture"):
    val source = Source.fromResource("histmersion/project-edges.tsv")
    val reached = try
      source
        .getLines()
        .toVector
        .map(_.split("\t").toVector)
        .collect {
          case Vector(part, _, ("compile" | "runtime"), fixture)
              if fixture.startsWith("plugin-fixtures-") && part != fixture =>
            part
        }
    finally source.close()
    assertEquals(reached, Vector.empty)

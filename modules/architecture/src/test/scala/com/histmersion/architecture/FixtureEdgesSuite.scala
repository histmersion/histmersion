package com.histmersion
package architecture

import munit.FunSuite

import scala.io.Source

final class FixtureEdgesSuite extends FunSuite:
  private val domainSurfaces: Set[String] =
    Set("automation", "catalogue", "media", "library", "research", "personal").map(_ + "-surface")

  private val serverParts: Set[String] =
    Set(
      "server-util",
      "server-personal",
      "server-automation-runs",
      "server-automation-agents",
      "server-catalogue",
      "server-media",
      "server-library",
      "server-research",
      "server-data",
      "server"
    )

  private val serverFixtures: Set[(String, String)] =
    serverParts.flatMap(part => Set(part -> "plugin-fixtures-media-trace", part -> "plugin-fixtures-hello-ai"))

  test("only the plugin testkit's and the server parts' tests see a plugin fixture"):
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
      Set("plugin-testkit" -> "plugin-fixtures-testkit-probe") ++ serverFixtures
    )

  test(
    "every test-only edge is one of the owner's: the plugin fixtures, util.http's fixtures, the wire samples and the server parts' tests' console and CLI"
  ):
    val source = Source.fromResource("histmersion/project-edges.tsv")
    val edges = try
      source
        .getLines()
        .toVector
        .map(_.split("\t").toVector)
        .collect {
          case Vector(part, _, "test", target) if !(part.startsWith("plugins-") && target == "plugin-testkit") =>
            part -> target
        }
        .toSet
    finally source.close()
    assertEquals(
      edges,
      Set(
        "plugin-testkit" -> "plugin-fixtures-testkit-probe",
        "server" -> "console",
        "server" -> "cli",
        "server-automation-runs" -> "cli",
        "server-catalogue" -> "console",
        "server" -> "util-http-fixtures",
        "util-http-infra" -> "util-http-fixtures",
        "server" -> "wire-samples",
        "web" -> "wire-samples-js"
      ) ++ serverFixtures ++ domainSurfaces.map(_ -> "wire-samples")
    )

  test(
    "the wire samples reach only the server's, the web's and the domain surfaces' tests, never a main or runtime class path"
  ):
    val source = Source.fromResource("histmersion/project-edges.tsv")
    val reaching = try
      source
        .getLines()
        .toVector
        .map(_.split("\t").toVector)
        .collect {
          case Vector(part, _, configuration, target @ ("wire-samples" | "wire-samples-js"))
              if configuration != "part" =>
            (part, configuration, target)
        }
        .toSet
    finally source.close()
    assertEquals(
      reaching,
      Set(("server", "test", "wire-samples"), ("web", "test", "wire-samples-js")) ++
        domainSurfaces.map(surface => (surface, "test", "wire-samples"))
    )

  test("util.http's fixtures reach only the server's and util-http-infra's tests, never a main or runtime class path"):
    val source = Source.fromResource("histmersion/project-edges.tsv")
    val reaching = try
      source
        .getLines()
        .toVector
        .map(_.split("\t").toVector)
        .collect {
          case Vector(part, _, configuration, "util-http-fixtures") if configuration != "part" => part -> configuration
        }
        .toSet
    finally source.close()
    assertEquals(reaching, Set("server" -> "test", "util-http-infra" -> "test"))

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

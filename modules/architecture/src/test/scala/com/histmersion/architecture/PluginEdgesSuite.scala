package com.histmersion
package architecture

import munit.FunSuite

import scala.annotation.tailrec
import scala.io.Source

final class PluginEdgesSuite extends FunSuite:
  private def table: Vector[(String, String, String, String)] =
    val source = Source.fromResource("histmersion/project-edges.tsv")
    try
      source.getLines().toVector.map(_.split("\t").toVector).map {
        case Vector(part, kind, configuration, target) => (part, kind, configuration, target)
        case other                                     => fail(s"malformed project edge: ${other.mkString(",")}")
      }
    finally source.close()

  private val serverParts: Vector[String] = Vector(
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

  test("the resolver reaches files through storage and keeps its compile edges explicit"):
    val compile = table.collect { case ("plugin-resolver", _, "compile", target) => target }.toSet
    assertEquals(compile, Set("console", "util-storage-infra"))

  test("every server part loads every first-party plugin and the CLI loads only Calibre through runtime edges"):
    val rows = table
    val plugins = rows.collect { case (id, "plugin", "part", _) => id }.toSet
    val runtime = rows.collect { case (id, _, "runtime", target) => id -> target }.toSet
    assert(plugins.nonEmpty)
    assertEquals(runtime, plugins.flatMap(plugin => serverParts.map(_ -> plugin)) + ("cli" -> "plugins-calibre"))
    assert(!runtime.exists((_, target) => target.startsWith("plugin-fixtures-")))
    assert(!runtime.exists((_, target) => target == "plugin-testkit"))

  test("no server part's compile graph can reach plugins or their upstream parts"):
    val rows = table
    val compile = rows.collect { case (id, _, "compile", target) => id -> target }.groupMap(_._1)(_._2)
    @tailrec def reachable(pending: List[String], seen: Set[String]): Set[String] = pending match
      case Nil                                 => seen
      case head :: tail if seen.contains(head) => reachable(tail, seen)
      case head :: tail => reachable(compile.getOrElse(head, Vector.empty).toList ++ tail, seen + head)
    val forbidden = rows.collect { case (id, "plugin" | "upstream" | "plugin-fixture" | "plugin-testkit", "part", _) =>
      id
    }.toSet
    serverParts.foreach(part => assertEquals(reachable(List(part), Set.empty).intersect(forbidden), Set.empty[String]))

  test("the CLI compiles against the guarded host and config without plugin or database implementations"):
    val rows = table
    val compile = rows.collect { case (id, _, "compile", target) => id -> target }.groupMap(_._1)(_._2)
    assert(compile("cli").contains("util-plugins-host"))
    assert(compile("cli").contains("util-plugins-config"))
    @tailrec def reachable(pending: List[String], seen: Set[String]): Set[String] = pending match
      case Nil                                 => seen
      case head :: tail if seen.contains(head) => reachable(tail, seen)
      case head :: tail => reachable(compile.getOrElse(head, Vector.empty).toList ++ tail, seen + head)
    val forbidden = rows.collect { case (id, "plugin" | "upstream" | "plugin-fixture" | "plugin-testkit", "part", _) =>
      id
    }.toSet ++ Set("util-database-infra", "util-plugins-infra", "util-http-infra", "util-process-infra")
    assertEquals(reachable(List("cli"), Set.empty).intersect(forbidden), Set.empty[String])

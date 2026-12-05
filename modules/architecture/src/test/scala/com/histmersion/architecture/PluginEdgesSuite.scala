package com.histmersion.architecture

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

  test("only the server loads every first-party plugin part through runtime edges"):
    val rows = table
    val plugins = rows.collect { case (id, "plugin", "part", _) => id }.toSet
    val runtime = rows.collect { case (id, _, "runtime", target) => id -> target }.toSet
    assert(plugins.nonEmpty)
    assertEquals(runtime, plugins.map("server" -> _))
    assert(!runtime.exists((_, target) => target.startsWith("plugin-fixtures-")))
    assert(!runtime.exists((_, target) => target == "plugin-testkit"))

  test("the server's compile graph cannot reach plugins or their upstream parts"):
    val rows = table
    val compile = rows.collect { case (id, _, "compile", target) => id -> target }.groupMap(_._1)(_._2)
    @tailrec def reachable(pending: List[String], seen: Set[String]): Set[String] = pending match
      case Nil                                 => seen
      case head :: tail if seen.contains(head) => reachable(tail, seen)
      case head :: tail => reachable(compile.getOrElse(head, Vector.empty).toList ++ tail, seen + head)
    val forbidden = rows.collect { case (id, "plugin" | "upstream" | "plugin-fixture" | "plugin-testkit", "part", _) =>
      id
    }.toSet
    assertEquals(reachable(List("server"), Set.empty).intersect(forbidden), Set.empty[String])

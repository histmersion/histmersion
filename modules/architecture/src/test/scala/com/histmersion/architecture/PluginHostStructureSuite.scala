package com.histmersion
package architecture

import munit.FunSuite

import scala.annotation.tailrec
import scala.io.Source

final class PluginHostStructureSuite extends FunSuite:
  test("the generation canary's stable source root belongs to the database-free host"):
    val source = Source.fromResource("histmersion/source-layout.tsv")
    val roots = try
      source
        .getLines()
        .toVector
        .map(_.split("\t").toVector)
        .collect { case part +: _ +: paths =>
          part -> paths
        }
        .toMap
    finally source.close()
    assert(roots("util-plugins-host").exists(_.endsWith("modules/util/plugins/infra/src/main/scala")))
    assert(roots("util-plugins-infra").forall(_.contains("modules/util/plugins/persistence/")))

  private def edges: Map[String, Vector[String]] =
    val source = Source.fromResource("histmersion/project-edges.tsv")
    try
      source
        .getLines()
        .toVector
        .map(_.split("\t").toVector)
        .collect { case Vector(part, _, "compile", target) =>
          part -> target
        }
        .groupMap(_._1)(_._2)
    finally source.close()

  test("the plugin host uses database-free HTTP and process implementations"):
    val graph = edges
    assertEquals(
      graph("util-plugins-host").toSet,
      Set("util-plugins-model", "util-http-transport", "util-process-launcher", "util-storage-infra", "boundary-faults")
    )
    assert(graph("util-plugins-infra").contains("util-plugins-host"))
    assert(graph("util-http-infra").contains("util-http-transport"))
    assert(graph("util-process-infra").contains("util-process-launcher"))
    @tailrec def reachable(pending: List[String], seen: Set[String]): Set[String] = pending match
      case Nil                                 => seen
      case head :: tail if seen.contains(head) => reachable(tail, seen)
      case head :: tail => reachable(graph.getOrElse(head, Vector.empty).toList ++ tail, seen + head)
    val reached = reachable(List("util-plugins-host"), Set.empty)
    assertEquals(
      reached.intersect(Set("util-database-infra", "util-http-infra", "util-process-infra", "util-plugins-infra")),
      Set.empty[String]
    )

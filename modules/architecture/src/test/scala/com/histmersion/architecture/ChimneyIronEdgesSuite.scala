package com.histmersion
package architecture

import munit.FunSuite

import scala.annotation.tailrec
import scala.io.Source

final class ChimneyIronEdgesSuite extends FunSuite:
  private val edges: Vector[(String, String, String)] =
    val source = Source.fromResource("histmersion/project-edges.tsv")
    try
      source
        .getLines()
        .toVector
        .map(_.split("\t").toVector)
        .collect { case Vector(part, _, configuration, target) => (part, configuration, target) }
    finally source.close()

  private def reached(from: String): Set[String] =
    @tailrec def loop(pending: List[String], seen: Set[String]): Set[String] = pending match
      case Nil                                 => seen
      case head :: tail if seen.contains(head) => loop(tail, seen)
      case head :: tail                        =>
        val next = edges.collect {
          case (`head`, "compile" | "runtime", target) if target != head => target
        }
        loop(next.toList ++ tail, seen + head)
    loop(List(from), Set.empty)

  test("the server derives newtype conversions with chimney-iron, given at compile time only"):
    assert(edges.contains(("server", "provided", "chimney-iron")), "server has no provided edge to chimney-iron")

  test("no part reaches chimney-iron through a compile or runtime edge, so no binary ships it"):
    val parts = edges.map(_._1).distinct.filterNot(_ == "chimney-iron")
    val carrying = parts.filter(part => reached(part).contains("chimney-iron"))
    assertEquals(carrying, Vector.empty[String])
    assert(!reached("server").contains("chimney-iron"))

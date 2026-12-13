package com.histmersion.architecture

import munit.FunSuite
import scala.io.Source

final class OperationsEdgesSuite extends FunSuite:
  test("the operations runtime sees the kernels, the fault boundary and the runtime model, and nothing else"):
    val source = Source.fromResource("histmersion/project-edges.tsv")
    val seen = try
      source
        .getLines()
        .toVector
        .map(_.split("\t").toVector)
        .collect { case Vector("operations", _, "compile", target) =>
          target
        }
        .toSet
    finally source.close()
    assertEquals(seen, Set("domain-kernel", "wire-kernel", "boundary-faults", "util-runtime-model"))

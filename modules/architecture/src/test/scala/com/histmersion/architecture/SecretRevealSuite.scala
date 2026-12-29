package com.histmersion
package architecture

import munit.FunSuite

import scala.io.Source

final class SecretRevealSuite extends FunSuite:
  private def compiled: Vector[(String, String)] =
    val source = Source.fromResource("histmersion/project-edges.tsv")
    try
      source
        .getLines()
        .toVector
        .map(_.split("\t").toVector)
        .collect { case Vector(from, _, "compile", target) => from -> target }
    finally source.close()

  test("only the process launcher reveals a secret into a program, through boundary-process"):
    assertEquals(compiled.collect { case (from, "boundary-process") => from }.toSet, Set("util-process-launcher"))

  test("boundary-process sees nothing but the newtype kernel"):
    assertEquals(compiled.collect { case ("boundary-process", target) => target }.toSet, Set("newtype"))

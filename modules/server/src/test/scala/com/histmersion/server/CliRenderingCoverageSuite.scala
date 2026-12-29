package com.histmersion
package server

import cli.CatalogueRendering
import kernel.boundary.text.Show.shown

import munit.FunSuite

final class CliRenderingCoverageSuite extends FunSuite:
  test("every command the server offers the CLI has a Markdown renderer, so no list prints raw JSON"):
    val composition = TestComposition(LibraryOracleServer.bundled, Vector.empty, TestComposition.owner).composition
    val rendering = CatalogueRendering.every
    val unrendered = composition.listing.commands
      .filterNot(rendering.renders)
      .map(_.words.map(_.shown).mkString(" "))
      .sorted
    assertEquals(unrendered, Vector.empty[String])

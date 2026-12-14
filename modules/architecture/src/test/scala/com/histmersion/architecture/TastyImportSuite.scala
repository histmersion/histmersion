package com.histmersion
package architecture

import arch4s.core.TypeName
import arch4s.importer.TastyImporter
import munit.FunSuite

import java.nio.file.Path

final class TastyImportSuite extends FunSuite:
  test("arch4s imports next's own Scala 3.10 TASTy with the pinned inspector"):
    val compiled = Path.of(TopLevel.getClass.getProtectionDomain.nn.getCodeSource.nn.getLocation.nn.toURI.nn)
    val imported = TastyImporter.importPaths(Seq(compiled))
    assert(imported.byFullName(TypeName("com.histmersion.architecture.TopLevel")).nonEmpty)
    assert(imported.types.exists(_.members.nonEmpty))

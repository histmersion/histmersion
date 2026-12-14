package com.histmersion
package architecture

import arch4s.core.TypeName
import arch4s.importer.TastyImporter
import munit.FunSuite

import java.nio.file.Path
import scala.concurrent.duration.Duration

final class TastyImportSuite extends FunSuite:
  override val munitTimeout: Duration = Duration(5, "min")

  test("arch4s imports next's own Scala 3.10 TASTy with the pinned inspector"):
    val compiled = Path.of(TopLevel.getClass.getProtectionDomain.nn.getCodeSource.nn.getLocation.nn.toURI.nn)
    val imported = TastyImporter.importPaths(Seq(compiled))
    assert(imported.byFullName(TypeName("com.histmersion.architecture.TopLevel")).nonEmpty)
    assert(imported.types.exists(_.members.nonEmpty))

  test("the compiled inputs include application services and their contract suites"):
    assert(TastyModel.production.byFullName(TypeName("com.histmersion.domain.personal.BookmarkService")).nonEmpty)
    assert(TastyModel.tests.byFullName(TypeName("com.histmersion.domain.personal.BookmarkServiceContract")).nonEmpty)

  test("arch4s 0.1.0 retains nested twins but collapses a trait and its companion"):
    val model = TastyModel.fixtures
    val name = "com.histmersion.architecture.canaries.imports.Port"
    val port = model.byFullName(TypeName(name)).getOrElse(fail("the port was not imported"))
    assert(port.isTrait)
    assert(model.byFullName(TypeName(name + ".Live")).nonEmpty)
    assert(model.byFullName(TypeName(name + ".InMemory")).nonEmpty)
    assert(!port.methods.exists(_.name == "live"))

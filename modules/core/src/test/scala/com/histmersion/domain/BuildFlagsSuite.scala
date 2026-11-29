package com.histmersion
package domain

import com.histmersion.config.*
import com.histmersion.api.given
import com.histmersion.config.given

import java.nio.file.{Files, Path}

class BuildFlagsSuite extends munit.FunSuite:

  private val root = Path.of(sys.props.getOrElse("histmersion.repoRoot", "."))

  test("a pattern match on a non-Matchable type is an error in EVERY source file"):
    val build = Files.readString(root.resolve("build.sbt"))
    assert(build.contains("\"-Wconf:id=E165:e\""), "build.sbt must keep -Wconf:id=E165:e, unscoped")
    assert(!build.contains("-Wconf:id=E165&src="), "the E165 error must not be narrowed to some files")

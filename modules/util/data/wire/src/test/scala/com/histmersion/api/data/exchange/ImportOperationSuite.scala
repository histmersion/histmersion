package com.histmersion
package api.data.exchange

import api.kernel.operation.{Command, Surfaces}

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import munit.FunSuite

final class ImportOperationSuite extends FunSuite:
  test("direct and kept import requests retain their selections and reject unknown fields"):
    val kept = readFromString[Merge.Imported.Request](
      """{"bundle":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","dryRun":true}"""
    )
    assertEquals(kept.archive, None)
    assertEquals(kept.dryRun, Some(Merge.Imported.DryRun(literal = true)))
    assertEquals(readFromString[Merge.Imported.Request](writeToString(kept)), kept)
    val direct = readFromString[Merge.Imported.Request]("""{"archive":"AAEC/w=="}""")
    assertEquals(direct.bundle, None)
    assertEquals(direct.archive.flatMap(Merge.Imported.Archive.decoded), Some(Vector(0, 1, 2, 255).map(_.toByte)))
    assertEquals(Merge.Imported.Archive.decoded(Merge.Imported.Archive("%%%")), None)
    val _ = intercept[JsonReaderException](readFromString[Merge.Imported.Request]("""{"dryrun":true}"""))

  test("import projections read the import verdict and retain distinct preview switches"):
    val direct = BundleOperations.projection(BundleOperations.Import).getOrElse(fail("direct import projection"))
    val kept = MergeOperations.projection(MergeOperations.Import).getOrElse(fail("kept import projection"))
    val plan = MergeOperations.projection(MergeOperations.Plan).getOrElse(fail("plan projection"))
    val verdict = Some(Vector(Command.Parameter.Name("ok")))
    assertEquals(direct.verdict, verdict)
    assertEquals(kept.verdict, verdict)
    assertEquals(plan.verdict, Some(Vector(Command.Parameter.Name("ok"))))
    assertEquals(direct.switches, Vector(Command.Parameter.Name("dryRun")))
    assertEquals(kept.switches, direct.switches)
    assertEquals(plan.switches, Vector(Command.Parameter.Name("all")))
    assertEquals(MergeOperations.operation(MergeOperations.Import).surfaces, Surfaces.All)

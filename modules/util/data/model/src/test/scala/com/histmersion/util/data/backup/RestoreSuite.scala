package com.histmersion
package util.data.backup

import util.process.ExitCode

import munit.FunSuite

final class RestoreSuite extends FunSuite:
  private def timeoutSetting: Vector[Restore.Warning] = Vector(
    Restore.Warning("pg_restore: error: could not execute query: ERROR:  unrecognized configuration parameter"),
    Restore.Warning("Command was: SET transaction_timeout = 0;"),
    Restore.Warning("pg_restore: error: could not execute query: ERROR:  must be owner of extension postgis"),
    Restore.Warning("Command was: COMMENT ON EXTENSION postgis IS 'PostGIS geometry';"),
    Restore.Warning("pg_restore: warning: errors ignored on restore: 2")
  )

  test("a clean exit with no errors is accepted"):
    assertEquals(Restore.Warning.diagnosed(ExitCode(0), Vector.empty), Restore.Diagnosis(Vector.empty, Vector.empty))

  test("version-skew errors on session settings and extension comments are harmless when the summary counts them"):
    val diagnosis = Restore.Warning.diagnosed(ExitCode(1), timeoutSetting)
    assertEquals(diagnosis.harmful, Vector.empty)
    assertEquals(diagnosis.harmless.size, 2)

  test("a failed COPY, index or constraint is harmful even beside harmless errors"):
    val diagnosis = Restore.Warning.diagnosed(
      ExitCode(1),
      timeoutSetting.dropRight(1) ++ Vector(
        Restore.Warning("pg_restore: error: COPY failed for table \"sources\": ERROR:  No space left on device"),
        Restore.Warning("pg_restore: error: could not execute query: ERROR:  could not create unique index"),
        Restore.Warning("Command was: CREATE UNIQUE INDEX sources_pkey ON public.sources USING btree (id);"),
        Restore.Warning("pg_restore: warning: errors ignored on restore: 4")
      )
    )
    assertEquals(diagnosis.harmless.size, 2)
    assertEquals(diagnosis.harmful.size, 2)

  test("a non-zero exit the output does not explain is harmful"):
    assertEquals(Restore.Warning.diagnosed(ExitCode(1), Vector.empty).harmful.size, 1)
    assertEquals(
      Restore.Warning
        .diagnosed(ExitCode(1), Vector(Restore.Warning("pg_restore: [archiver] out of memory")))
        .harmful
        .size,
      1
    )
    assertEquals(
      Restore.Warning.diagnosed(ExitCode(1), timeoutSetting.dropRight(1)).harmful.size,
      1,
      "errors without the summary that counts them"
    )
    assertEquals(
      Restore.Warning
        .diagnosed(
          ExitCode(1),
          timeoutSetting.dropRight(1) :+ Restore.Warning("pg_restore: warning: errors ignored on restore: 5")
        )
        .harmful
        .size,
      1,
      "a summary counting errors the output does not show"
    )

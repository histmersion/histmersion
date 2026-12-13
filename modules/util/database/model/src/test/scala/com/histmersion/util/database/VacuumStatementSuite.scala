package com.histmersion
package util.database

import munit.FunSuite

final class VacuumStatementSuite extends FunSuite:
  test("vacuum qualifies and quotes the whole identifier and makes analyze explicit"):
    assertEquals(
      Schema.Table.vacuum(Schema.Table("sources"), Schema.Analyze.Refresh),
      "VACUUM (ANALYZE) public.\"sources\""
    )
    assertEquals(
      Schema.Table.vacuum(Schema.Table("odd\"; DROP TABLE sources;--"), Schema.Analyze.Keep),
      "VACUUM public.\"odd\"\"; DROP TABLE sources;--\""
    )

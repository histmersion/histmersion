package com.histmersion
package server

import munit.FunSuite

import scala.concurrent.duration.Duration

final class MediaBundleReplaySuite extends FunSuite:
  override val munitTimeout: Duration = Duration(5, "min")

  test("media empty and since imports preserve original bytes and semantic links"):
    FrozenImportReplay.replay(
      suite = "MediaOracleSuite",
      answer = "media/exchange.txt",
      instance = "xsrc",
      imports = Vector(36, 53),
      headings = Map(
        36 -> "# imported into an empty collection",
        53 -> "# the changes since the shared history imported into a copy"
      ),
      rowHeadings = Map(53 -> "# the copy's rows"),
      columns = MediaApplyReplaySuite.tables,
      normalized = MediaApplyReplaySuite.row
    )

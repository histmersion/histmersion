package com.histmersion
package domain.library.agents

import api.library.query.Query
import domain.automation.agents.ToolResultCap
import kernel.Newtype
import kernel.boundary.text.Show.shown

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

final class QueryRowsSuite extends FunSuite:
  private object Text extends Newtype[String, Pure]:
    def cell(text: String): Query.Cell = Query.Cell.lift.carried(carry(text))

  private object Number extends Newtype[Int, Pure]:
    def count(rows: Int): Query.Count = Query.Count.lift.carried(carry(rows))

  private def result(rows: Int, truncated: Query.Truncated): Query =
    Query(
      columns = Vector(Query.Column("citekey"), Query.Column("status")),
      rows =
        (1 to rows).toVector.map(row => Vector(Some(Text.cell(s"ck${row.toString}")), Some(Query.Cell("current")))),
      rowCount = Number.count(rows),
      truncated = truncated,
      elapsedMs = Query.Millis(3L)
    )

  private def caps: ToolResultCap =
    ToolResultCap(ToolResultCap.Chars(100000), ToolResultCap.Chars(4000), ToolResultCap.Rows(50))

  test("a query shows at most its row cap, marked, with how to ask for less"):
    val shown = LibraryAgentTools.rowsShown(result(120, Query.Truncated.complete), caps).shown
    assert(shown.startsWith("### 50 row(s) (truncated by the row cap)"), shown.take(80))
    assert(shown.contains("| ck50 |") && !shown.contains("| ck51 |"), "50 rows")
    assert(shown.contains("70 more rows not shown") && shown.contains("never a whole table"), shown.takeRight(200))

  test("rows the server's own row cap hid are counted as more"):
    val shown = LibraryAgentTools.rowsShown(result(500, Query.Truncated.truncated), caps).shown
    assert(shown.contains("450+ more rows"), shown.takeRight(200))

  test("a query within the row cap renders as its operation renders it"):
    val few = result(3, Query.Truncated.complete)
    assertEquals(LibraryAgentTools.rowsShown(few, caps), Query.markdown(few))

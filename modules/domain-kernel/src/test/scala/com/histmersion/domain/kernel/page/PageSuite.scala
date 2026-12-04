package com.histmersion.domain.kernel.page

import munit.FunSuite

final class PageSuite extends FunSuite:
  private val rows = Vector("a", "b", "c", "d", "e")

  test("a page holds at most its size from its offset, and counts every row"):
    assertEquals(Page(size = Page.Size(2), from = Page.Offset(1)).of(rows), Page.Of(Vector("b", "c"), Page.Total(5)))
    assertEquals(Page(size = Page.Size(10), from = Page.Offset(3)).of(rows), Page.Of(Vector("d", "e"), Page.Total(5)))

  test("a page past the last row is empty and still counts every row"):
    assertEquals(
      Page(size = Page.Size(2), from = Page.Offset(9)).of(rows),
      Page.Of(Vector.empty[String], Page.Total(5))
    )

  test("the first page starts at the first row"):
    assertEquals(Page.first(Page.Size(3)).of(rows).items, Vector("a", "b", "c"))
    assertEquals(Page.Size(1).first(rows), Vector("a"))

  test("a size is from 1 to 1000 and an offset is never negative"):
    assert(compileErrors("Page.Size(0)").nonEmpty)
    assert(compileErrors("Page.Size(1001)").nonEmpty)
    assert(compileErrors("Page.Offset(-1)").nonEmpty)

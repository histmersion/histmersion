package com.histmersion.domain.kernel.paging

import munit.FunSuite

final class PagingSuite extends FunSuite:
  private val rows = Vector("a", "b", "c", "d", "e")

  test("a page holds at most its size from its offset, and counts every row"):
    assertEquals(
      Paging(size = Paging.Size(2), from = Paging.Offset(1)).of(rows),
      Paging.Paged(Vector("b", "c"), Paging.Total(5))
    )
    assertEquals(
      Paging(size = Paging.Size(10), from = Paging.Offset(3)).of(rows),
      Paging.Paged(Vector("d", "e"), Paging.Total(5))
    )

  test("a page past the last row is empty and still counts every row"):
    assertEquals(
      Paging(size = Paging.Size(2), from = Paging.Offset(9)).of(rows),
      Paging.Paged(Vector.empty[String], Paging.Total(5))
    )

  test("the first page starts at the first row"):
    assertEquals(Paging.first(Paging.Size(3)).of(rows).items, Vector("a", "b", "c"))
    assertEquals(Paging.Size(1).first(rows), Vector("a"))

  test("a size is from 1 to 1000 and an offset is never negative"):
    assert(compileErrors("Paging.Size(0)").nonEmpty)
    assert(compileErrors("Paging.Size(1001)").nonEmpty)
    assert(compileErrors("Paging.Offset(-1)").nonEmpty)

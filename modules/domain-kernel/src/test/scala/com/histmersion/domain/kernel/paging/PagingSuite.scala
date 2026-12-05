package com.histmersion.domain.kernel.paging

import munit.FunSuite

final class PagingSuite extends FunSuite:
  private val rows: Vector[String] = Vector("a", "b", "c", "d", "e")

  test("a page holds at most its size from its offset, and counts every row"):
    assertEquals(
      Paging(size = Paging.Size(2), from = Paging.Offset(1)).of(rows),
      Paging.Paged(Vector("b", "c"), Paging.Total(5))
    )
    assertEquals(
      Paging(size = Paging.Size(10), from = Paging.Offset(3)).of(rows),
      Paging.Paged(Vector("d", "e"), Paging.Total(5))
    )

  test("an asked size is kept from 1 to 1000; more is 1000, none or less than 1 the default"):
    val default = Paging.Size(200)
    assertEquals(Paging.Asked.size(Some(Paging.Asked(7)), default), Paging.Size(7))
    assertEquals(Paging.Asked.size(Some(Paging.Asked(1000)), default), Paging.Size(1000))
    assertEquals(Paging.Asked.size(Some(Paging.Asked(5000)), default), Paging.Size(1000))
    assertEquals(Paging.Asked.size(Some(Paging.Asked(0)), default), default)
    assertEquals(Paging.Asked.size(Some(Paging.Asked(-3)), default), default)
    assertEquals(Paging.Asked.size(None, default), default)

  test("a page past the last row is empty and still counts every row"):
    assertEquals(
      Paging(size = Paging.Size(2), from = Paging.Offset(9)).of(rows),
      Paging.Paged(Vector.empty[String], Paging.Total(5))
    )

  test("the next page follows while rows remain; the last page starts on a boundary and is never empty"):
    val paging = Paging(size = Paging.Size(2), from = Paging.Offset(0))
    val total = paging.of(rows).total
    assertEquals(paging.next(total), Some(Paging(size = Paging.Size(2), from = Paging.Offset(2))))
    assertEquals(Paging(size = Paging.Size(2), from = Paging.Offset(4)).next(total), None)
    assertEquals(Paging.last(total, Paging.Size(2)), Paging.Offset(4))
    assertEquals(Paging.last(total, Paging.Size(5)), Paging.Offset(0))
    assertEquals(
      Paging.last(Paging.first(Paging.Size(3)).of(Vector.empty[String]).total, Paging.Size(3)),
      Paging.Offset(0)
    )

  test("the first page starts at the first row"):
    assertEquals(Paging.first(Paging.Size(3)).of(rows).items, Vector("a", "b", "c"))
    assertEquals(Paging.Size(1).first(rows), Vector("a"))

  test("a size is from 1 to 1000 and an offset is never negative"):
    assert(compileErrors("Paging.Size(0)").nonEmpty)
    assert(compileErrors("Paging.Size(1001)").nonEmpty)
    assert(compileErrors("Paging.Offset(-1)").nonEmpty)

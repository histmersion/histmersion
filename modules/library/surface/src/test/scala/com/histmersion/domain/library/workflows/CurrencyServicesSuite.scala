package com.histmersion
package domain.library.workflows

import domain.library.Citekey
import domain.library.acquisition.Worklist
import domain.library.sources.Source
import util.nonempty.NonEmptyVector

import munit.FunSuite

final class CurrencyServicesSuite extends FunSuite:
  test("a removed source link is omitted from currency targets"):
    val key = Citekey("zqmissing2000_source")
    val missing = NonEmptyVector.one(Source.Problem.Missing(key))
    assertEquals(CurrencyServices.loaded(Vector(key), _ => Left(missing)), Right(Vector.empty))

  test("a failed source read retains every problem and stops before reading another target"):
    val missing = Citekey("zqmissing2000_source")
    val key = Citekey("zqfailed2000_source")
    val unread = Citekey("zqunread2000_source")
    val failures =
      NonEmptyVector.of(Source.Problem.Renamed(former = key, current = unread), Worklist.Problem.Unavailable)
    val result = CurrencyServices.loaded(
      Vector(missing, key, unread),
      selected =>
        if selected == missing then Left(NonEmptyVector.one(Source.Problem.Missing(missing)))
        else if selected == key then Left(failures)
        else fail("a refused target must stop the load")
    )
    assertEquals(result, Left(failures))

  test("a missing source combined with another read failure is refused"):
    val key = Citekey("zqfailed2000_source")
    val failures = NonEmptyVector.of(Source.Problem.Missing(key), Worklist.Problem.Unavailable)
    assertEquals(CurrencyServices.loaded(Vector(key), _ => Left(failures)), Left(failures))

package com.histmersion
package web.explore.results

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import scala.annotation.tailrec

final class PagedLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  final private case class Row(key: Int, label: String) derives CanEqual

  private given Paged.Keyed[Row, Int] = _.key

  private val listed: Gen[Vector[Row]] =
    Gen.listOf(Gen.zip(Gen.choose(0, 60), Gen.alphaStr)).map(_.toVector.map((key, label) => Row(key, label)))

  private def paged(rows: Vector[Row], size: Int): Paged[Row, Int] =
    val pages = rows.grouped(size).toVector
    @tailrec def loop(index: Int, held: Paged[Row, Int]): Paged[Row, Int] =
      if index >= pages.size then held
      else loop(index + 1, held.appended(pages(index), Option.when(index + 1 < pages.size)((index + 1) * size)))
    loop(0, Paged.empty[Row, Int])

  private def firstOfEach(rows: Vector[Row]): Vector[Row] =
    rows.zipWithIndex.collect { case (row, index) if !rows.take(index).exists(_.key == row.key) => row }

  test("pages appended in the server's order give the whole list, each row once in its first place"):
    holds(Prop.forAll(listed, Gen.choose(1, 25))((rows, size) => paged(rows, size).rows == firstOfEach(rows)))

  test("paging does not depend on the page size"):
    holds(Prop.forAll(listed, Gen.choose(1, 25), Gen.choose(1, 25)) { (rows, one, other) =>
      paged(rows, one).rows == paged(rows, other).rows
    })

  test("a further page never moves a row already shown"):
    holds(Prop.forAll(listed, listed) { (first, second) =>
      val shown = Paged.first[Row, Int, Int](first, Some(1))
      val more = shown.appended(second, None)
      more.rows.take(shown.rows.size) == shown.rows && more.ranked.take(shown.rows.size) == shown.ranked
    })

  test("ranks are total: every row has one, no two share one, and they follow the rows"):
    holds(Prop.forAll(listed, Gen.choose(1, 25)) { (rows, size) =>
      val ranked = paged(rows, size).ranked
      val ranks = ranked.map(_._1)
      ranks.distinct.size == ranks.size && ranks == ranks.sorted && ranked.map(_._2) == paged(rows, size).rows
    })

  test("the last page's continuation is kept, and none ends the list"):
    holds(Prop.forAll(listed, Gen.choose(1, 25))((rows, size) => paged(rows, size).next.isEmpty))
    assertEquals(Paged.first[Row, Int, Int](Vector(Row(1, "a")), Some(20)).next, Some(20))

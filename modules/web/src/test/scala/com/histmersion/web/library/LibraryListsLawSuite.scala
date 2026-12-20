package com.histmersion
package web.library

import web.explore.results.Paged

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}
import org.scalajs.dom.document

import scala.annotation.tailrec

final class LibraryListsLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  private given Paged.Keyed[String, String]:
    def key(row: String): String = row

  @tailrec
  private def advanced(offsets: List[Int], cursor: LibraryLists.Cursor[Int]): LibraryLists.Cursor[Int] = offsets match
    case head :: tail => advanced(tail, cursor.forward(head))
    case Nil          => cursor

  @tailrec
  private def retreated(count: Int, cursor: LibraryLists.Cursor[Int]): LibraryLists.Cursor[Int] =
    if count <= 0 then cursor else retreated(count - 1, cursor.back)

  @tailrec
  private def appended(pages: List[Vector[String]], held: Paged[String, Int]): Paged[String, Int] = pages match
    case head :: tail => appended(tail, held.appended(head, None))
    case Nil          => held

  test("moving forward then backward restores the cursor and its history"):
    holds(Prop.forAll(Gen.listOf(Gen.posNum[Int]), Gen.posNum[Int]) { (offsets, next) =>
      val before = advanced(offsets, LibraryLists.Cursor.first[Int])
      before.forward(next).back == before
    })

  test("moving backward from the first page is idempotent"):
    val first = LibraryLists.Cursor.first[Int]
    assertEquals(first.back.back, first)

  test("table navigation leaves text editing and item menus to their own keys"):
    assert(LibraryLists.editing(document.createElement("input")))
    assert(LibraryLists.editing(document.createElement("textarea")))
    assert(LibraryLists.editing(document.createElement("select")))
    val menu = document.createElement("details")
    val button = document.createElement("button")
    val _ = menu.appendChild(button)
    assert(LibraryLists.editing(button))
    assert(!LibraryLists.editing(document.createElement("div")))

  test("concatenating pages preserves the server's total order at every page size"):
    holds(Prop.forAll(Gen.listOf(Gen.alphaStr), Gen.choose(1, 50)) { (input, size) =>
      val ordered = input.toVector.distinct.sorted
      val pages = ordered.grouped(size).toVector
      val joined = appended(pages.toList, Paged.empty[String, Int])
      joined.rows == ordered && joined.ranked.map(_._1).sorted == joined.ranked.map(_._1)
    })

  test("turning back through every cursor returns to the first page"):
    holds(Prop.forAll(Gen.listOf(Gen.posNum[Int])) { offsets =>
      val last = advanced(offsets, LibraryLists.Cursor.first[Int])
      retreated(offsets.size, last) == LibraryLists.Cursor.first[Int]
    })

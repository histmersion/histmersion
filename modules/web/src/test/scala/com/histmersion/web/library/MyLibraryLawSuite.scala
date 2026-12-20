package com.histmersion
package web.library

import api.kernel.time.Year
import api.library.Citekey
import api.personal.{Note, Target, UnreadPage}
import api.research.articles.Slug
import web.explore.Filter
import web.kernel.route.Hashed
import web.windows.{UiState, WindowKey}

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class MyLibraryLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  test("item targets open the same typed source and article keys"):
    assertEquals(MyLibrary.window(MyLibrary.source(Citekey("x:y"))), Some(WindowKey.Source(Citekey("x:y"))))
    assertEquals(MyLibrary.window(MyLibrary.article(Slug("two words"))), Some(WindowKey.Article(Slug("two words"))))

  test("a saved view restores the complete page state, including library and open windows"):
    holds(Prop.forAll(Gen.option(Gen.oneOf(Year(-1300L), Year(-1L), Year(1L)))) { start =>
      val original = UiState.none
        .filtered(_.during(start = start, end = Some(Year(2000L))))
        .showing(Vector(WindowKey.About))
        .catalogued(_.shelved(LibraryPage.Shelf.Bookmarks))
      val target = MyLibrary.view(original)
      target.view.exists(saved => summon[Hashed[UiState]].state(Hashed.entries(LibraryPage.written(saved))) == original)
    })

  test("different saved views never share an item identity"):
    val initial = MyLibrary.view(UiState.none)
    val changed = MyLibrary.view(UiState.none.filtered(_.searching(Filter.words("bronze"))))
    assert(!MyLibrary.same(left = initial, right = changed))

  test("a Markdown draft keeps its indentation and line breaks while blank drafts are absent"):
    assertEquals(MyLibrary.noteText("  **A note**\n\n  a quote\n"), Some(Note.Text("  **A note**\n\n  a quote\n")))
    assertEquals(MyLibrary.noteText(" \n "), None)

  test("an empty unread page never offers another page, even when the total is larger"):
    assertEquals(MyLibrary.next(UnreadPage(Vector.empty, UnreadPage.Total(20), UnreadPage.Offset(10))), None)

  test("unread paging advances by the actual page length and stops at the total"):
    val row = UnreadPage.Row(
      Target.Kind.Source,
      Target.Key("smith"),
      Target.Title("Smith"),
      Vector.empty,
      year = None,
      None,
      periodStart = None,
      periodEnd = None
    )
    assertEquals(
      MyLibrary.next(UnreadPage(Vector(row), UnreadPage.Total(2), UnreadPage.Offset(0))),
      Some(UnreadPage.Offset(1))
    )
    assertEquals(MyLibrary.next(UnreadPage(Vector(row), UnreadPage.Total(2), UnreadPage.Offset(1))), None)

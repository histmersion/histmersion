package com.histmersion
package domain.research.articles

import munit.FunSuite

final class TextMergeSuite extends FunSuite:
  test("independent changes merge with blank lines and trailing newline retained"):
    val result = TextMerge(
      base = Article.Body("Intro.\n\nMiddle.\n\nEnd.\n"),
      left = Article.Body("Intro at home.\n\nMiddle.\n\nEnd.\n"),
      right = Article.Body("Intro.\n\nMiddle.\n\nEnd at work.\n")
    ).result
    assertEquals(result.body, Some(Article.Body("Intro at home.\n\nMiddle.\n\nEnd at work.\n")))

  test("overlapping changes expose the common text and both alternatives"):
    val result = TextMerge(
      base = Article.Body("Intro.\n\nMiddle.\n\nEnd."),
      left = Article.Body("Intro.\n\nMiddle at home.\n\nEnd."),
      right = Article.Body("Intro.\n\nMiddle at work.\n\nEnd.")
    ).result
    assertEquals(result.body, None)
    assertEquals(
      result.hunks,
      Vector(
        TextMerge.Hunk.Agreed(Vector(TextMerge.Line("Intro."), TextMerge.Line(""))),
        TextMerge.Hunk.Conflict(
          base = Vector(TextMerge.Line("Middle.")),
          left = Vector(TextMerge.Line("Middle at home.")),
          right = Vector(TextMerge.Line("Middle at work."))
        ),
        TextMerge.Hunk.Agreed(Vector(TextMerge.Line(""), TextMerge.Line("End.")))
      )
    )

  test("equal and unchanged sides preserve exact text including empty bodies"):
    Vector(Article.Body(""), Article.Body("𐎀\n\n"), Article.Body("same\nsame\n")).foreach { body =>
      val changed = Article.Body("changed\n")
      assertEquals(TextMerge(base = body, left = changed, right = changed).result.body, Some(changed))
      assertEquals(TextMerge(base = body, left = body, right = changed).result.body, Some(changed))
      assertEquals(TextMerge(base = body, left = changed, right = body).result.body, Some(changed))
    }

  test("insertions at the same position conflict and identical insertions agree"):
    val base = Article.Body("a\nb")
    val left = Article.Body("a\nx\nb")
    val right = Article.Body("a\ny\nb")
    assertEquals(TextMerge(base = base, left = left, right = right).result.body, None)
    assertEquals(TextMerge(base = base, left = left, right = left).result.body, Some(left))

  test("separate deletion and insertion merge across repeated lines"):
    assertEquals(
      TextMerge(
        base = Article.Body("a\nrepeat\nrepeat\nz"),
        left = Article.Body("a\nrepeat\nz"),
        right = Article.Body("a\nrepeat\nrepeat\nz\nnew")
      ).result.body,
      Some(Article.Body("a\nrepeat\nz\nnew"))
    )

  test("an insertion has no base lines while replacement of a blank line retains that line"):
    val left = Article.Body("a\nx\nb")
    val right = Article.Body("a\ny\nb")
    val insertion = TextMerge(base = Article.Body("a\nb"), left = left, right = right).result
    val replacement = TextMerge(base = Article.Body("a\n\nb"), left = left, right = right).result
    val changes = Vector(TextMerge.Line("x")) -> Vector(TextMerge.Line("y"))
    assertEquals(
      insertion.hunks.collect { case value @ TextMerge.Hunk.Conflict(_, _, _) => value },
      Vector(TextMerge.Hunk.Conflict(base = Vector.empty, left = changes._1, right = changes._2))
    )
    assertEquals(
      replacement.hunks.collect { case value @ TextMerge.Hunk.Conflict(_, _, _) => value },
      Vector(TextMerge.Hunk.Conflict(base = Vector(TextMerge.Line("")), left = changes._1, right = changes._2))
    )

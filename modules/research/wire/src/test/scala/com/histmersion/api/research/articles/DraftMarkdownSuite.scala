package com.histmersion
package api.research.articles

import api.kernel.problem.Problem
import api.library.formatting.{FormatIssue, FormatRule}
import kernel.boundary.text.Show.shown

import munit.FunSuite

final class DraftMarkdownSuite extends FunSuite:
  private def sentence(places: Vector[Draft.Place], flaw: Draft.Flaw): String = Draft.problem(places, flaw).text.shown

  test("each flaw reads as master's sentence, its places first, an edit labelled with its op and anchor"):
    val first = Draft.Place.Edited(Draft.Index(1), Draft.Op.Delete, Draft.Anchor("no such passage"))
    assertEquals(
      sentence(Vector(first, Draft.Place.Anchor), Draft.Flaw.Unanchored),
      "edit 1 (delete \"no such passage\"): anchor: it is not in the article — copy it exactly from the current " +
        "body (earlier edits included)"
    )
    assertEquals(
      sentence(Vector(first), Draft.Flaw.Ambiguous(Draft.Anchor("[[a]]."), Draft.Count(3))),
      "edit 1 (delete \"no such passage\"): the edit anchor '[[a]].' matches 3 places — quote more of it so it " +
        "matches one"
    )
    assertEquals(sentence(Vector.empty, Draft.Flaw.Required(Draft.Name("text"))), "text is required")
    assertEquals(
      sentence(Vector(Draft.Place.Text), Draft.Flaw.Textless),
      "text: a replace with no new text — give the text, or use delete to remove the passage"
    )
    assertEquals(
      sentence(Vector(Draft.Place.Refused, Draft.Place.Text), Draft.Flaw.Dangling(Draft.Name("ghost2020_x"))),
      "its text is refused: text: [[ghost2020_x]] is neither a citekey nor an article"
    )
    assertEquals(
      sentence(Vector(Draft.Place.Text), Draft.Flaw.Escaped),
      "text: escaped link brackets (\\[\\[…\\]\\]) link nothing"
    )
    assertEquals(
      sentence(Vector.empty, Draft.Flaw.SourcesCited),
      "a hand-written Sources cited section (the page generates it)"
    )
    assertEquals(
      sentence(Vector.empty, Draft.Flaw.NotUsed),
      "a hand-written Not used section: the page generates it from the article's filter and its reasons"
    )
    assertEquals(
      sentence(Vector.empty, Draft.Flaw.Method),
      "a hand-written Method note: the page generates it (the filter, its counts, the statuses, the edges)"
    )
    assertEquals(sentence(Vector.empty, Draft.Flaw.Empty), "the body is empty")
    assertEquals(
      sentence(
        Vector.empty,
        Draft.Flaw.Uncited(
          Draft.Name(
            "A paragraph that goes on A paragraph that goes on A paragraph that goes on A paragraph that goes on"
          )
        )
      ),
      "still a paragraph with no [[citekey]]: \"A paragraph that goes on A paragraph that goes on A paragraph that goes on A par\""
    )

  test("filler lists its first three matches and how many more; a formatting error its rule, message and excerpt"):
    assertEquals(
      sentence(Vector.empty, Draft.Flaw.Filler(Vector(Draft.Name("it is important to note")))),
      "banned filler — it is important to note"
    )
    assertEquals(
      sentence(
        Vector.empty,
        Draft.Flaw.Filler(Vector(Draft.Name("a"), Draft.Name("b"), Draft.Name("c"), Draft.Name("d"), Draft.Name("e")))
      ),
      "banned filler — a, b, c (+2 more)"
    )
    val issue = FormatIssue(
      rule = FormatRule.HtmlTag,
      severity = FormatIssue.Severity.Error,
      field = FormatIssue.Field.Body,
      line = FormatIssue.Line(3),
      column = FormatIssue.Column(1),
      excerpt = FormatIssue.Excerpt("<div> `x`"),
      message = FormatIssue.Message("an HTML tag is never closed"),
      fix = None
    )
    assertEquals(
      sentence(Vector(Draft.Place.Formatting), Draft.Flaw.Formatted(issue)),
      "formatting: html-tag — an HTML tag is never closed · `<div> 'x'`"
    )
    assertEquals(Draft.problem(Vector.empty, Draft.Flaw.Empty).group, Problem.Group("draft"))
    assertEquals(Draft.problem(Vector.empty, Draft.Flaw.Empty).`case`, Problem.Case("Empty"))

  private def checked(edits: Vector[Draft.Result], problems: Vector[Problem], fatal: Draft.Fatal): Draft.Checked =
    Draft.Checked(
      body = Article.Body("b"),
      edits = edits,
      fatal = fatal,
      kind = Article.Kind("concept"),
      problems = problems,
      slug = Slug("zr_walls"),
      wordsAfter = Draft.Words(50),
      wordsBefore = Draft.Words(52)
    )

  test("the Markdown is master's: each edit's fate, then no problem, or the problems and whether one is fatal"):
    val applied = Draft.Result(
      anchor = Draft.Anchor("## Unresolved"),
      index = Draft.Index(1),
      op = Draft.Op.Delete,
      problem = None,
      text = Draft.Passage("")
    )
    assertNoDiff(
      Draft.Checked.markdown(checked(Vector(applied), Vector.empty, Draft.Fatal(literal = false))).shown,
      """## Check of [[zr_walls]] (concept)
        |
        |52 → 50 words.
        |
        |### Edits
        |
        |- edit 1 (delete "## Unresolved"): applies
        |
        |### Result
        |
        |No problems: these are the checks code runs on the answer, and it would pass them.""".stripMargin
    )
    val empty = Draft.problem(Vector.empty, Draft.Flaw.Empty)
    val missing = Draft.problem(Vector(Draft.Place.Anchor), Draft.Flaw.Unanchored)
    val failed = Draft.Result(
      anchor = Draft.Anchor("x"),
      index = Draft.Index(1),
      op = Draft.Op.Replace,
      problem = Some(missing),
      text = Draft.Passage("y")
    )
    assertNoDiff(
      Draft.Checked.markdown(checked(Vector(failed), Vector(empty), Draft.Fatal(literal = true))).shown,
      """## Check of [[zr_walls]] (concept)
        |
        |52 → 50 words.
        |
        |### Edits
        |
        |- edit 1 (replace "x"): anchor: it is not in the article — copy it exactly from the current body (earlier edits included)
        |
        |### Result
        |
        |1 problem, at least one FATAL (never written):
        |
        |- the body is empty""".stripMargin
    )
    assertNoDiff(
      Draft.Checked.markdown(checked(Vector.empty, Vector(empty, empty), Draft.Fatal(literal = false))).shown,
      """## Check of [[zr_walls]] (concept)
        |
        |52 → 50 words.
        |
        |### Result
        |
        |2 problems:
        |
        |- the body is empty
        |- the body is empty""".stripMargin
    )

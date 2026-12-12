package com.histmersion
package domain.research.articles

import domain.library.Citekey
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

final class DraftSuite extends FunSuite:
  private object Text extends Newtype[String, Pure]:
    def of(text: String): T = carry(text)

  private def written(text: String): Article.Body = Article.Body.lift.carried(Text.of(text))
  private def prose(text: String): Draft.Prose = Draft.Prose.lift.carried(Text.of(text))

  private def text: String =
    """Tin reached the Aegean by sea [[knapp2016_tin]].
      |
      |The ship carried copper [[knapp2016_tin]].
      |
      |## Disagreements
      |
      |Two dates are argued [[knapp2016_tin]].
      |""".stripMargin

  private def body: Article.Body = written(text)

  private def goodText: String =
    """Tin reached the Aegean by sea [[knapp2016_tin]].
      |
      |## Disagreements
      |
      |Two dates are argued [[knapp2016_tin]].
      |
      |## Open questions
      |
      |The source of the tin is open [[knapp2016_tin]].
      |""".stripMargin

  private def good: Article.Body = written(goodText)

  private def corpus(sections: Draft.Sections): Draft.Corpus =
    Draft.Corpus(
      sources = Set(Citekey("knapp2016_tin")),
      targets = Set(Slug("knapp2016_tin"), Slug("sea_peoples"), Slug("atlantis")),
      sections = sections
    )

  private def unfiltered: Draft.Corpus = corpus(Draft.Sections.Given)

  private def replace(anchor: Draft.Anchor, text: Draft.Passage): Draft.Edit =
    Draft.Edit(op = Draft.Op.Replace, anchor = anchor, text = Some(text))

  private def applied(edits: Draft.Edit*): Draft.Applied =
    Draft.applied(before = body, draft = Draft.Edits(edits.toVector), corpus = unfiltered)

  private def issues(done: Draft.Applied): Vector[Option[Draft.Issue]] = done.results.map(_.issue)

  test("replace, insertAfter, insertBefore and delete each change only their anchor"):
    assertEquals(
      applied(replace(Draft.Anchor("by sea"), Draft.Passage("by sea, from the east"))).body,
      written(text.replace("by sea", "by sea, from the east"))
    )
    assertEquals(
      applied(
        Draft.Edit(
          op = Draft.Op.InsertAfter,
          anchor = Draft.Anchor("Two dates are argued [[knapp2016_tin]]."),
          text = Some(Draft.Passage("\n\nA third is not [[knapp2016_tin]]."))
        )
      ).body,
      written(
        text.replace(
          "Two dates are argued [[knapp2016_tin]].",
          "Two dates are argued [[knapp2016_tin]].\n\nA third is not [[knapp2016_tin]]."
        )
      )
    )
    assertEquals(
      applied(
        Draft.Edit(
          op = Draft.Op.InsertBefore,
          anchor = Draft.Anchor("Two dates"),
          text = Some(Draft.Passage("Probably "))
        )
      ).body,
      written(text.replace("Two dates", "Probably Two dates"))
    )
    assertEquals(
      applied(
        Draft.Edit(
          op = Draft.Op.Delete,
          anchor = Draft.Anchor("The ship carried copper [[knapp2016_tin]]."),
          text = None
        )
      ).body,
      written(text.replace("The ship carried copper [[knapp2016_tin]].\n\n", ""))
    )
    assertEquals(
      Draft
        .applied(
          before = Article.Body("A b. C d. E f."),
          draft = Draft.Edits(Vector(Draft.Edit(op = Draft.Op.Delete, anchor = Draft.Anchor("C d."), text = None))),
          corpus = unfiltered
        )
        .body,
      Article.Body("A b. E f.")
    )

  test("a replace without text is no delete, an empty anchor or a missing insert text is required; nothing changes"):
    Vector(None, Some(Draft.Passage("")), Some(Draft.Passage("   "))).foreach { passage =>
      val done = applied(Draft.Edit(op = Draft.Op.Replace, anchor = Draft.Anchor("by sea"), text = passage))
      assertEquals(done.body, body)
      assertEquals(issues(done), Vector(Some(Draft.Issue.at(Draft.Place.Text, Draft.Flaw.Textless))))
    }
    assertEquals(
      issues(applied(Draft.Edit(op = Draft.Op.Delete, anchor = Draft.Anchor("  "), text = None))),
      Vector(Some(Draft.Issue.plain(Draft.Flaw.Required(Draft.Field.Anchor))))
    )
    assertEquals(
      issues(applied(Draft.Edit(op = Draft.Op.InsertBefore, anchor = Draft.Anchor("by sea"), text = None))),
      Vector(Some(Draft.Issue.plain(Draft.Flaw.Required(Draft.Field.Text))))
    )
    assertEquals(
      issues(
        applied(Draft.Edit(op = Draft.Op.InsertAfter, anchor = Draft.Anchor("by sea"), text = Some(Draft.Passage(" "))))
      ),
      Vector(Some(Draft.Issue.plain(Draft.Flaw.Required(Draft.Field.Text))))
    )

  test("an anchor is matched with its whitespace normalised, and nothing else"):
    def on(anchor: Draft.Anchor): Draft.Applied =
      Draft.applied(
        before = Article.Body("Tin reached the Aegean\nby sea [[knapp2016_tin]]."),
        draft = Draft.Edits(Vector(replace(anchor, Draft.Passage("the Aegean by ship")))),
        corpus = unfiltered
      )
    assertEquals(
      on(Draft.Anchor("the Aegean   by sea")).body,
      Article.Body("Tin reached the Aegean by ship [[knapp2016_tin]].")
    )
    assertEquals(
      issues(on(Draft.Anchor("the aegean by sea"))),
      Vector(Some(Draft.Issue.at(Draft.Place.Anchor, Draft.Flaw.Unanchored)))
    )

  test("a missing or ambiguous anchor is reported and skipped, labelled with its edit; the next edit still applies"):
    val done = applied(
      replace(Draft.Anchor("by land"), Draft.Passage("by sea")),
      Draft.Edit(op = Draft.Op.Delete, anchor = Draft.Anchor("[[knapp2016_tin]]."), text = None),
      replace(Draft.Anchor("Tin"), Draft.Passage("Tin metal"))
    )
    val ambiguous = Draft.Flaw.Ambiguous(Draft.Anchor("[[knapp2016_tin]]."), Draft.Count.of(3))
    assertEquals(done.body, written(text.replace("Tin reached", "Tin metal reached")))
    assertEquals(
      issues(done),
      Vector(Some(Draft.Issue.at(Draft.Place.Anchor, Draft.Flaw.Unanchored)), Some(Draft.Issue.plain(ambiguous)), None)
    )
    assertEquals(
      done.results.map(_.labelled),
      Vector(
        Some(
          Draft.Issue(
            Vector(Draft.Place.Edited(Draft.Index(1), Draft.Op.Replace, Draft.Anchor("by land")), Draft.Place.Anchor),
            Draft.Flaw.Unanchored
          )
        ),
        Some(
          Draft.Issue(
            Vector(Draft.Place.Edited(Draft.Index(2), Draft.Op.Delete, Draft.Anchor("[[knapp2016_tin]]."))),
            ambiguous
          )
        ),
        None
      )
    )

  test("edits apply in order: a later anchor is looked up in the text the earlier ones produced"):
    val first = replace(Draft.Anchor("by sea"), Draft.Passage("by the sea route"))
    val second = Draft.Edit(
      op = Draft.Op.InsertAfter,
      anchor = Draft.Anchor("the sea route"),
      text = Some(Draft.Passage(" from Cyprus"))
    )
    assertEquals(applied(first, second).body, written(text.replace("by sea", "by the sea route from Cyprus")))
    assertEquals(
      issues(applied(second, first)),
      Vector(Some(Draft.Issue.at(Draft.Place.Anchor, Draft.Flaw.Unanchored)), None)
    )

  test("an edit whose text links to nothing is refused with its reason; the rest apply"):
    val done = applied(
      Draft.Edit(
        op = Draft.Op.InsertAfter,
        anchor = Draft.Anchor("by sea"),
        text = Some(Draft.Passage(" [[ghost2020_x]]"))
      ),
      replace(Draft.Anchor("Two dates"), Draft.Passage("Three dates"))
    )
    assertEquals(done.body, written(text.replace("Two dates", "Three dates")))
    assertEquals(
      issues(done),
      Vector(
        Some(Draft.Issue(Vector(Draft.Place.Refused, Draft.Place.Text), Draft.Flaw.Dangling(prose("ghost2020_x")))),
        None
      )
    )

  test("a draft is edits or a body, not both and not neither; a blank body is none"):
    val one = Vector(Draft.Edit(op = Draft.Op.Delete, anchor = Draft.Anchor("x"), text = None))
    assertEquals(Draft.of(Vector.empty, None).left.map(_.toVector), Left(Vector(Draft.Problem.Undrafted)))
    assertEquals(
      Draft.of(Vector.empty, Some(Article.Body("  \n"))).left.map(_.toVector),
      Left(Vector(Draft.Problem.Undrafted))
    )
    assertEquals(Draft.of(one, Some(Article.Body("b"))).left.map(_.toVector), Left(Vector(Draft.Problem.Overdrafted)))
    assertEquals(Draft.of(one, Some(Article.Body(" "))), Right(Draft.Edits(one)))
    assertEquals(Draft.of(Vector.empty, Some(Article.Body("b"))), Right(Draft.Whole(Article.Body("b"))))

  test("an edit's head is its anchor with spaces collapsed, cut at 48 characters"):
    assertEquals(
      Draft.Anchor.head(Draft.Anchor.lift.carried(Text.of("a  long\nanchor " * 10))),
      Draft.Anchor("a long anchor a long anchor a long anchor a long…")
    )
    assertEquals(Draft.Anchor.head(Draft.Anchor("  short  ")), Draft.Anchor("short"))

  private def checked(before: Article.Body, draft: Draft, at: Draft.Corpus): Draft.Checked =
    Draft.checked(
      slug = Slug("tin"),
      kind = Article.Kind.Word("concept"),
      applied = Draft.applied(before = before, draft = draft, corpus = at),
      corpus = at,
      formattedBefore = Vector.empty,
      formattedAfter = Vector.empty
    )

  test("a whole draft is checked with the same rules: a dangling link is fatal, a Sources cited heading a problem"):
    val bad =
      checked(Article.Body(""), Draft.Whole(Article.Body("Tin [[ghost2020_x]].\n\n## Sources cited\n")), unfiltered)
    assertEquals(bad.fatal, Draft.Fatal.Fatal)
    assertEquals(
      bad.issues,
      Vector(
        Draft.Issue.at(Draft.Place.Text, Draft.Flaw.Dangling(prose("ghost2020_x"))),
        Draft.Issue.plain(Draft.Flaw.SourcesCited)
      )
    )
    assertEquals(bad.after, Article.Body("Tin [[ghost2020_x]].\n\n## Sources cited"))
    val ok = checked(Article.Body(""), Draft.Whole(good), unfiltered)
    assertEquals((ok.issues, ok.fatal, ok.results), (Vector.empty, Draft.Fatal.Recoverable, Vector.empty))
    assertEquals((Draft.Words.of(ok.before), Draft.Words.of(ok.after)), (Draft.Words(0), Draft.Words(25)))

  test("a link problem the stored body already had is reported but not fatal; an emptied body is fatal"):
    val old = written(goodText + "\nOld [[ghost2020_x]] link [[knapp2016_tin]].\n")
    val kept =
      checked(old, Draft.Edits(Vector(replace(Draft.Anchor("Two dates"), Draft.Passage("Three dates")))), unfiltered)
    assertEquals(kept.fatal, Draft.Fatal.Recoverable)
    assertEquals(kept.issues, Vector(Draft.Issue.at(Draft.Place.Text, Draft.Flaw.Dangling(prose("ghost2020_x")))))
    val emptied = checked(
      good,
      Draft.Edits(
        Vector(
          Draft.Edit(op = Draft.Op.Delete, anchor = Draft.Anchor.lift.carried(Text.of(goodText.trim)), text = None)
        )
      ),
      unfiltered
    )
    assertEquals((emptied.fatal, emptied.issues), (Draft.Fatal.Fatal, Vector(Draft.Issue.plain(Draft.Flaw.Empty))))

  test("escaped links, uncited paragraphs (three at most; a citekey-shaped link cites) and filler are found"):
    val found = checked(
      Article.Body(""),
      Draft.Whole(
        Article.Body(
          "One \\[\\[knapp2016_tin\\]\\] escaped.\n\nTwo [[atlantis]], [[sea_peoples]] cites.\n\nTwo [[atlantis]].\n\nThree.\n\nFour.\n\nFive.\n\n" +
            "It is important to note, interestingly, notably, of course [[knapp2016_tin]]."
        )
      ),
      unfiltered
    )
    assertEquals(
      found.issues,
      Vector(
        Draft.Issue.at(Draft.Place.Text, Draft.Flaw.Escaped),
        Draft.Issue.plain(Draft.Flaw.Uncited(prose("One \\[\\[knapp2016_tin\\]\\] escaped."))),
        Draft.Issue.plain(Draft.Flaw.Uncited(prose("Two [[atlantis]]."))),
        Draft.Issue.plain(Draft.Flaw.Uncited(prose("Three."))),
        Draft.Issue.plain(
          Draft.Flaw.Filler(Vector("it is important to note", "interestingly", "notably", "of course").map(prose))
        )
      )
    )
    assertEquals(found.fatal, Draft.Fatal.Fatal)

  test("a list lead-in, headings, fences, quotes, tables and _notes_ are no prose paragraphs"):
    val found = checked(
      Article.Body(""),
      Draft.Whole(
        Article.Body(
          "## Heading\n\nThe kinds:\n- one [[knapp2016_tin]]\n- two [[knapp2016_tin]]\n\n```\ncode\n```\n\n> quoted\n\n" +
            "| a | b |\n\n_Method: by hand_\n\nCited [[knapp2016_tin]]\nacross two lines."
        )
      ),
      unfiltered
    )
    assertEquals(found.issues, Vector.empty)
    val leadIn =
      checked(Article.Body(""), Draft.Whole(Article.Body("The kinds:\n\nCited [[knapp2016_tin]].")), unfiltered)
    assertEquals(leadIn.issues, Vector(Draft.Issue.plain(Draft.Flaw.Uncited(prose("The kinds:")))))

  test("with a filter, a hand-written Not used section and Method note are problems; without one they are not"):
    val notes = written(goodText + "\n## Not used\n\n- [[knapp2016_tin]] — x\n\n_Method: by hand_\n")
    assertEquals(
      checked(Article.Body(""), Draft.Whole(notes), corpus(Draft.Sections.Generated)).issues,
      Vector(Draft.Issue.plain(Draft.Flaw.NotUsed), Draft.Issue.plain(Draft.Flaw.Method))
    )
    assertEquals(checked(Article.Body(""), Draft.Whole(notes), unfiltered).issues, Vector.empty)

  test("the kind asked wins, else the stored one, else concept; a new article's sections are generated"):
    assertEquals(Draft.kind(Some(Article.Kind.Word(" Index ")), None), Article.Kind.Word("Index"))
    assertEquals(Draft.kind(Some(Article.Kind.Word("  ")), None), Article.Kind.Word("concept"))
    assertEquals(Draft.kind(None, None), Article.Kind.Word("concept"))
    assertEquals(Draft.sections(None), Draft.Sections.Generated)

  test("a body's words are its runs of non-space"):
    assertEquals(Draft.Words.of(Article.Body("  one two\n\nthree  ")), Draft.Words(3))
    assertEquals(Draft.Words.of(Article.Body("")), Draft.Words(0))

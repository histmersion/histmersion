package com.histmersion
package domain.research.workflows

import domain.automation.agents.RunSteps
import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.sources.Source
import domain.research.articles.{Article, Draft, Slug}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

final class CompileDraftSuite extends FunSuite:
  private val slug = Slug("zq-tin")
  private val kind = Article.Kind.Word("concept")
  private val tin = Citekey("zq2019_tin")
  private val wreck = Citekey("zq2020_wreck")
  private val walls = Citekey("zq2022_walls")
  private val statuses =
    Map(tin -> Source.Status.Current, wreck -> Source.Status.Contested, walls -> Source.Status.Current)

  private def fact(citekey: Citekey): CompileEvidence.Fact =
    CompileEvidence.Fact(citekey, Source.Title("A study"), Some(Year(2020)), statuses(citekey))

  private val evidence = CompileEvidence.Evidence(
    filter = CompileEvidence.Line("search {topics:[tin]}"),
    total = CompileEvidence.Count(3),
    sources = Vector(fact(tin), fact(wreck), fact(walls)),
    weights = Vector(
      CompileEvidence.Weight(tin, CompileEvidence.Count(2)),
      CompileEvidence.Weight(wreck, CompileEvidence.Count(1)),
      CompileEvidence.Weight(walls, CompileEvidence.Count(0))
    ),
    edges = Vector.empty,
    disputed = Vector(wreck),
    notUsed = Vector(CompileEvidence.Omitted(walls, Article.Rationale("about walls")))
  )

  private val clean =
    "Tin reached the Aegean by sea [[zq2019_tin]].\n\n## Disagreements\n\n" +
      "The origin is contested: [[zq2020_wreck]] (contested) places it in Central Asia [[zq2019_tin]].\n\n" +
      "## Open questions\n\nThe mines are unknown [[zq2019_tin]]."

  private def answer(
      body: String,
      title: String = "Tin",
      summary: String = "Where the Aegean's tin came from.",
      section: Option[String] = None,
      reasons: Vector[(String, String)] = Vector.empty
  ): CompileDraft.Answer =
    CompileDraft.Answer(
      title = Typed.text(title),
      summary = Typed.text(summary),
      body = Typed.text(body),
      section = section.map(Typed.text),
      reasons = reasons.map((citekey, reason) =>
        CompileDraft.ReasonAnswer(citekey = Typed.text(citekey), reason = Typed.text(reason))
      )
    )

  private object Typed extends Newtype[String, Pure]:
    def text(value: String): CompileDraft.Text = CompileDraft.Text.lift.carried(carry(value))
    def body(value: String): Article.Body = Article.Body.lift.carried(carry(value))

  private def asked(
      mode: CompileDraft.Mode = CompileDraft.Mode.Create,
      title: Option[Article.Title] = Some(Article.Title("Tin")),
      current: Article.Body = Article.Body("")
  ): CompileDraft.Asked =
    CompileDraft.Asked(slug, mode, title, kind, current, evidence, ReviewPanel.Count(500))

  private def corpus(asked: CompileDraft.Asked, said: CompileDraft.Answer): Option[CompileDraft.Corpus] =
    CompileDraft.combined(asked.mode, asked.current, said).toOption.map { body =>
      val known = Set(tin, wreck, walls)
      val sections = Draft.Corpus(sources = known, targets = Set.empty, sections = Draft.Sections.Generated)
      val applied = Draft.applied(before = asked.current, draft = Draft.Whole(body), corpus = sections)
      CompileDraft.Corpus(
        Draft.checked(
          slug = slug,
          kind = kind,
          applied = applied,
          corpus = sections,
          formattedBefore = Vector.empty,
          formattedAfter = Vector.empty
        ),
        known,
        statuses
      )
    }

  private def checked(
      said: CompileDraft.Answer,
      round: RunSteps.Round,
      on: CompileDraft.Asked = asked()
  ): Either[RunSteps.Feedback, CompileDraft.Drafted] =
    CompileDraft.checked(said, on, corpus(on, said), round)

  test("a clean draft passes: its citations, and the extraction's reason for the source it leaves out"):
    val drafted = checked(answer(body = clean), RunSteps.Round.More).fold(why => fail(why.toString), identity)
    assertEquals(drafted.cited, Vector(tin, wreck))
    assertEquals(drafted.problems, Vector.empty)
    assertEquals(drafted.reasons, Vector(CompileDraft.Reason(walls, Article.Rationale("about walls"))))
    assertEquals(drafted.notUsed, Vector(CompileDraft.Text("zq2022_walls: about walls")))
    assertEquals(drafted.summary, Some(Article.Summary("Where the Aegean's tin came from.")))
    assertEquals(drafted.section, None)
    assertEquals(drafted.filter, evidence.filter)

  test("an uncited paragraph, a source outside the table and an unstated status go back; on the last round they stay"):
    val flawed = clean.replace(
      "is contested: [[zq2020_wreck]] (contested)",
      "is argued: [[zq2020_wreck]]"
    ) + "\n\nNothing cites this paragraph at all." +
      "\n\nThe walls fell [[zq2022_walls]]."
    checked(answer(body = flawed), RunSteps.Round.More) match
      case Left(feedback) =>
        val text = feedback.toString
        assert(text.contains("cites no source"), text)
        assert(text.contains("[[zq2022_walls]] is cited but has no claim"), text)
        assert(text.contains("does not state its status (contested)"), text)
      case Right(other) => fail(s"sent back, not ${other.toString}")
    val kept = checked(answer(body = flawed), RunSteps.Round.Last).fold(why => fail(why.toString), identity)
    assertEquals(kept.problems.size, 3, kept.problems.toString)
    assertEquals(kept.reasons, Vector.empty)

  test("a fatal flaw goes back even on the last round: a link to nothing, an empty text, an unknown heading"):
    assert(checked(answer(body = clean + "\n\nA ghost [[zq2099_ghost]]."), RunSteps.Round.Last).isLeft)
    assert(checked(answer(body = "  "), RunSteps.Round.Last).isLeft)
    val extending = asked(mode = CompileDraft.Mode.Extend, current = Typed.body(clean))
    assert(
      checked(
        answer(body = "More [[zq2019_tin]].", section = Some("## Elsewhere")),
        RunSteps.Round.Last,
        extending
      ).isLeft
    )

  test("reasons: the writer's wins, one for a cited or an unfiltered source goes back, a new article needs a title"):
    val reasoned = answer(body = clean, reasons = Vector("[[ZQ2022_walls]]" -> "  later   trade  "))
    assertEquals(
      checked(reasoned, RunSteps.Round.More).map(_.reasons),
      Right(Vector(CompileDraft.Reason(walls, Article.Rationale("later trade"))))
    )
    val wrong = answer(body = clean, reasons = Vector("zq2019_tin" -> "cited", "zq2099_ghost" -> "outside"))
    checked(wrong, RunSteps.Round.More) match
      case Left(feedback) =>
        assert(feedback.toString.contains("which the text cites"), feedback.toString)
        assert(feedback.toString.contains("which the filter does not return"), feedback.toString)
      case Right(other) => fail(s"sent back, not ${other.toString}")
    val untitled = asked(title = None)
    assert(checked(answer(body = clean, title = " ", summary = ""), RunSteps.Round.More, untitled).isLeft)
    assertEquals(
      checked(answer(body = clean, title = " Tin trade "), RunSteps.Round.More, untitled).map(_.title),
      Right(Article.Title("Tin trade"))
    )

  test("extending appends the new text under the named heading; creating ignores a heading"):
    val current = Typed.body(clean)
    val added =
      answer(body = "A newer study is contested: [[zq2020_wreck]] (contested).", section = Some("## Disagreements"))
    val body = CompileDraft.combined(CompileDraft.Mode.Extend, current, added).fold(why => fail(why.toString), identity)
    val text = body.toString
    assert(
      text.indexOf("A newer study") > text.indexOf("## Disagreements") &&
        text.indexOf("A newer study") < text.indexOf("## Open questions"),
      text
    )
    val extended = checked(added, RunSteps.Round.More, asked(mode = CompileDraft.Mode.Extend, current = current))
      .fold(why => fail(why.toString), identity)
    assertEquals(extended.section, Some(Article.Patch.Section("## Disagreements")))
    assertEquals(extended.cited, Vector(wreck))
    assertEquals(CompileDraft.section(CompileDraft.Mode.Create, added), None)

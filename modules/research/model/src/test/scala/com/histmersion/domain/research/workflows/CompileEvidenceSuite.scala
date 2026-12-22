package com.histmersion
package domain.research.workflows

import domain.automation.agents.RunSteps
import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.citations.{Cited, Edge}
import domain.library.findings.Finding
import domain.library.sources.Source
import domain.research.articles.Article
import domain.research.articles.review.Ledger
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.util.Locale

final class CompileEvidenceSuite extends FunSuite:
  private val tin = Citekey("zq2019_tin")
  private val record = CompileEvidence.Text(
    "Summary:\nThe tin of the Uluburun cargo came from Central Asia.\n\nText:\nIsotopes point to the Taurus mines as well."
  )
  private val limits = CompileEvidence.Limits(CompileEvidence.Count(2), ReviewPanel.MinRatio(0.9))

  private def claim(stated: (String, String), sure: Option[String] = None): CompileEvidence.ClaimAnswer =
    CompileEvidence.ClaimAnswer(
      claim = Typed.text(stated._1),
      quote = Typed.text(stated._2),
      date = Some(CompileEvidence.Text("c. 1300 BCE")),
      place = None,
      confidence = Typed.text(sure.getOrElse("high"))
    )

  private val asia = "the tin came from Central Asia" -> "The tin of the Uluburun cargo came from Central Asia."
  private val cornwall = "tin from Cornwall" -> "The tin came from Cornwall."

  private object Typed extends Newtype[String, Pure]:
    def text(value: String): CompileEvidence.Text = CompileEvidence.Text.lift.carried(carry(value))

  private def answer(claims: CompileEvidence.ClaimAnswer*): CompileEvidence.Answer =
    CompileEvidence.Answer(CompileEvidence.Relevant.Relevant, CompileEvidence.Text("the tin trade"), claims.toVector)

  private def extracted(round: RunSteps.Round, claims: CompileEvidence.ClaimAnswer*) =
    CompileEvidence.checked(answer(claims*), tin, record, limits, round)

  test("a claim whose quote is in the record is kept with its ratio and confidence"):
    val kept = extracted(
      RunSteps.Round.More,
      claim(asia, Some(" Medium "))
    ).fold(why => fail(why.toString), identity)
    assertEquals(kept.claims.map(_.confidence), Vector(Finding.Confidence.Medium))
    assertEquals(kept.claims.map(_.ratio), Vector(Ledger.Evidence.Ratio(1.0)))
    assertEquals(kept.claims.flatMap(_.date), Vector(CompileEvidence.Text("c. 1300 BCE")))
    assertEquals(kept.notUsed, None)
    assertEquals(kept.dropped, Vector.empty)

  test("an unfound quote or an unknown confidence sends the answer back, every reason at once"):
    val refused = extracted(
      RunSteps.Round.More,
      claim(cornwall),
      claim(asia, Some("certain"))
    )
    refused match
      case Left(feedback) =>
        val text = feedback.toString
        assert(text.contains("claim 1") && text.contains("not in the record of [[zq2019_tin]]"), text)
        assert(text.contains("claim 2") && text.contains("'certain'"), text)
      case Right(other) => fail(s"sent back, not ${other.toString}")

  test("on the last round the unverifiable claims are dropped with a warning and the rest kept, at most the cap"):
    val kept = extracted(
      RunSteps.Round.Last,
      claim(cornwall),
      claim(asia),
      claim("The tin came from  central Asia" -> "The tin of the Uluburun cargo came from Central Asia."),
      claim("the Taurus mines" -> "Isotopes point to the Taurus mines as well."),
      claim("again the mines" -> "Isotopes point to the Taurus mines as well.")
    ).fold(why => fail(why.toString), identity)
    assertEquals(kept.claims.size, 2)
    assertEquals(kept.dropped.size, 2)
    assert(kept.dropped.forall(_.toString.startsWith("extract [[zq2019_tin]]: dropped — ")), kept.dropped.toString)

  test("an irrelevant source keeps no claim and is left out for its reason; without a reason it is sent back"):
    val irrelevant = CompileEvidence.Answer(
      CompileEvidence.Relevant.Irrelevant,
      CompileEvidence.Text("about another sea"),
      Vector.empty
    )
    assertEquals(
      CompileEvidence.checked(irrelevant, tin, record, limits, RunSteps.Round.More).map(_.notUsed),
      Right(Some(Article.Rationale("about another sea")))
    )
    val silent = CompileEvidence.Answer(CompileEvidence.Relevant.Irrelevant, CompileEvidence.Text(" "), Vector.empty)
    assert(CompileEvidence.checked(silent, tin, record, limits, RunSteps.Round.More).isLeft)
    assertEquals(
      CompileEvidence.checked(silent, tin, record, limits, RunSteps.Round.Last).map(_.notUsed),
      Right(Some(Article.Rationale("no claim could be verified in its record")))
    )

  test("the evidence model: due weight, the disagreements among the filter's sources, the disputed and Not used"):
    val wreck = Citekey("zq2020_wreck")
    val walls = Citekey("zq2022_walls")
    val gone = Citekey("zq2021_gone")
    def fact(citekey: Citekey, status: Source.Status) =
      CompileEvidence.Fact(citekey, Source.Title("A study"), Some(Year(2020)), status)
    val facts = Vector(
      fact(tin, Source.Status.Current),
      fact(wreck, Source.Status.Contested),
      fact(walls, Source.Status.Current),
      fact(gone, Source.Status.Retracted)
    )
    val withClaims = extracted(
      RunSteps.Round.More,
      claim(asia)
    ).fold(why => fail(why.toString), identity)
    def claimed(citekey: Citekey) = CompileEvidence.Extracted(citekey, withClaims.claims, None, Vector.empty)
    val found = Vector(
      withClaims,
      claimed(wreck),
      CompileEvidence.Extracted(walls, Vector.empty, Some(Article.Rationale("about walls")), Vector.empty),
      claimed(gone)
    )
    val challenge = Cited.Graph.Link(from = wreck, to = tin, kind = Edge.Kind.Challenges)
    val edges = Vector(
      challenge,
      challenge,
      Cited.Graph.Link(from = tin, to = wreck, kind = Edge.Kind.Cites),
      Cited.Graph.Link(from = wreck, to = Citekey("zq_outside"), kind = Edge.Kind.Refutes)
    )
    val evidence =
      CompileEvidence.evidence(CompileEvidence.Line("search {}"), CompileEvidence.Count(4), facts, found, edges)
    assertEquals(evidence.used, Vector(tin, wreck, gone))
    assertEquals(evidence.claims(walls), CompileEvidence.Count(0))
    assertEquals(evidence.edges, Vector(challenge))
    assertEquals(evidence.disputed, Vector(wreck, gone))
    assertEquals(
      evidence.notUsed,
      Vector(
        CompileEvidence.Omitted(walls, Article.Rationale("about walls")),
        CompileEvidence.Omitted(gone, Article.Rationale("retracted: may be cited only to note the retraction"))
      )
    )

  test("every confidence word reads, in any case and with spaces; nothing else does"):
    Finding.Confidence.values.foreach { value =>
      assertEquals(CompileEvidence.confidence(Typed.text(s" ${value.toString.toUpperCase(Locale.ROOT)} ")), Some(value))
    }
    assertEquals(CompileEvidence.confidence(CompileEvidence.Text("sure")), None)

package com.histmersion
package domain.library.workflows

import domain.automation.subjects.{Goal, OpenWork, Subject}
import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.acquisition.{Followup, Work, Worklist}
import kernel.Newtype

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.util.Locale

final class CurrencyCheckSuite extends FunSuite:
  private def target: Citekey = Citekey("zqold2000_claim")
  private def citing: Citekey = Citekey("zqnew2020_reply")
  private def goal: Goal.Slug = Goal.Slug("zq-goal")
  private def doi: Work.Doi = Work.Doi("10.5555/zq.reply")

  test("source limits preserve goal order and permit disabling the source scan"):
    val sources = Vector(target, citing)
    assertEquals(CurrencyCheck.Limit(1).first(sources), Vector(target))
    assertEquals(CurrencyCheck.Limit(3).first(sources), sources)
    assertEquals(CurrencyCheck.Limit(0).first(sources), Vector.empty)
    assertEquals(CurrencyCheck.Limit(-1).first(sources), Vector.empty)

  private def row(kind: Followup.Kind, held: Option[Citekey], identifier: Option[Work.Doi]): Followup.Proposed =
    Followup.Proposed(
      Followup(
        title = Some(Work.Title("A later reply")),
        year = Some(Year(2020L)),
        doi = identifier,
        arxiv = None,
        citedBy = None,
        influence = Followup.Influence.Influential,
        intents = Vector(Followup.Intent("result"), Followup.Intent("methodology")),
        contexts = Vector(Followup.Context("  "), Followup.Context("  The earlier claim is untenable.  "))
      ),
      kind,
      held
    )

  test("disagreements point from the citing source except for superseded-by"):
    Vector(
      (Followup.Kind.Refutes, Subject.lift.carried(citing), OpenWork.Text("refutes"), Subject.lift.carried(target)),
      (
        Followup.Kind.Challenges,
        Subject.lift.carried(citing),
        OpenWork.Text("challenges"),
        Subject.lift.carried(target)
      ),
      (
        Followup.Kind.Supersedes,
        Subject.lift.carried(target),
        OpenWork.Text("superseded_by"),
        Subject.lift.carried(citing)
      )
    ).foreach { (kind, from, edge, to) =>
      CurrencyCheck.Action.of(target, goal, row(kind, Some(citing), Some(doi))) match
        case CurrencyCheck.Action.Propose(value) =>
          assertEquals(value.citekey, from)
          assertEquals(value.edgeKind, Some(edge))
          assertEquals(value.target, Some(to))
          assertEquals(value.status, None)
          assertEquals(value.quote, None)
          assertEquals(
            value.evidence,
            Some(Words.evidence(kind))
          )
        case CurrencyCheck.Action.Acquire(_, _) | CurrencyCheck.Action.Ignore =>
          fail("a disagreement between held sources must become a proposal")
    }

  test("self-citations, confirmations, ordinary citations and an unidentified work create no action"):
    Followup.Kind.values.foreach { kind =>
      assert(CurrencyCheck.Action.of(target, goal, row(kind, Some(target), Some(doi))) match
        case CurrencyCheck.Action.Ignore                                          => true
        case CurrencyCheck.Action.Propose(_) | CurrencyCheck.Action.Acquire(_, _) => false)
    }
    Vector(Followup.Kind.Confirms, Followup.Kind.Cites).foreach { kind =>
      Vector(Some(citing), None).foreach { held =>
        assert(CurrencyCheck.Action.of(target, goal, row(kind, held, Some(doi))) match
          case CurrencyCheck.Action.Ignore                                          => true
          case CurrencyCheck.Action.Propose(_) | CurrencyCheck.Action.Acquire(_, _) => false)
      }
    }
    assert(CurrencyCheck.Action.of(target, goal, row(Followup.Kind.Refutes, None, None)) match
      case CurrencyCheck.Action.Ignore                                          => true
      case CurrencyCheck.Action.Propose(_) | CurrencyCheck.Action.Acquire(_, _) => false)

  test("an unheld disagreement with a DOI becomes goal-linked acquisition text"):
    CurrencyCheck.Action.of(target, goal, row(Followup.Kind.Refutes, None, Some(doi))) match
      case CurrencyCheck.Action.Acquire(identifier, text) =>
        assertEquals(identifier, doi)
        assertEquals(
          text,
          Worklist.Text(
            "A later reply (2020). https://doi.org/10.5555/zq.reply — refutes [[zqold2000_claim]] (currency check, goal zq-goal)"
          )
        )
      case CurrencyCheck.Action.Propose(_) | CurrencyCheck.Action.Ignore =>
        fail("an unheld disagreement must be queued")

  test("evidence retains only the first nonblank context and at most 400 characters"):
    val original = row(Followup.Kind.Refutes, Some(citing), Some(doi))
    val long =
      original.modify(_.followup.contexts).setTo(Vector(Words.longContext, Followup.Context("later")))
    CurrencyCheck.Action.of(target, goal, long) match
      case CurrencyCheck.Action.Propose(value) =>
        assertEquals(
          value.evidence,
          Some(Words.boundedEvidence)
        )
      case CurrencyCheck.Action.Acquire(_, _) | CurrencyCheck.Action.Ignore =>
        fail("a held disagreement must be proposed")

  private object Words extends Newtype[String, Pure]:
    def evidence(kind: Followup.Kind): OpenWork.Text = OpenWork.Text.lift.carried(
      carry(
        s"followups: the citing paper reads as '${kind.toString.toLowerCase(Locale.ROOT)}' (intents: result, methodology); context: The earlier claim is untenable."
      )
    )
    def longContext: Followup.Context = Followup.Context.lift.carried(carry("x" * 500))
    def boundedEvidence: OpenWork.Text = OpenWork.Text.lift.carried(
      carry(
        "followups: the citing paper reads as 'refutes' (intents: result, methodology); context: " + "x" * 400
      )
    )

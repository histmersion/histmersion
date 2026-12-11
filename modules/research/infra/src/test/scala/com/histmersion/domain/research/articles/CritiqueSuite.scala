package com.histmersion
package domain.research.articles

import domain.library.Citekey
import domain.library.citations.Edge
import domain.library.sources.Source

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class CritiqueSuite extends FunSuite:
  import CoverageWorld.*

  private def units: Vector[Set[Citekey]] =
    Vector(Set(alpha.citekey, beta.citekey), Set(gamma.citekey), Set(eps.citekey))

  private def known: Map[Citekey, Source] = sources.map(source => source.citekey -> source).toMap

  private def side(source: Source): Critique.Side =
    Critique.Side(source.citekey, Some(source.title), source.year, Critique.Citing.Cited, Critique.Mentions(1))

  private def pair(
      critic: Source,
      kind: Edge.Kind,
      criticised: Source,
      state: Critique.State,
      stored: Option[Critique.Reason]
  ): Critique =
    Critique(src = side(critic), kinds = Vector(kind), dst = side(criticised), state = state, reason = stored)

  test("every disagreement touching a cited work, once per directed pair: addressed, reasoned or open, in pair order"):
    val itself = link(from = alpha, kind = Edge.Kind.Refutes, to = alpha)
    val edges = Vector(superseded, references, refutes, challenges, itself)
    assertEquals(
      Critique.checklist(units, edges, Vector(reason), known),
      Vector(
        pair(critic = beta, Edge.Kind.Challenges, criticised = alpha, Critique.State.Addressed, None),
        pair(critic = gamma, Edge.Kind.SupersededBy, criticised = alpha, Critique.State.Open, None),
        pair(critic = gamma, Edge.Kind.Refutes, criticised = beta, Critique.State.Reasoned, Some(reason))
      )
    )

  test("the kinds of one pair are listed once in the checklist's order; a pair cited in no unit is left out"):
    val updates = link(from = beta, kind = Edge.Kind.Updates, to = alpha)
    val gone = source(
      Citekey("zrzeta2000_gone"),
      Source.Title("Gone"),
      delta.year.getOrElse(fail("year")),
      Source.Status.Current,
      Vector.empty,
      summary = None,
      low = 20L
    )
    val elsewhere = link(from = delta, kind = Edge.Kind.Refutes, to = gone)
    val found = Critique.checklist(units, Vector(updates, challenges, updates, elsewhere), Vector.empty, known)
    assertEquals(
      found.map(critique => (critique.src.citekey, critique.kinds, critique.dst.citekey)),
      Vector((beta.citekey, Vector(Edge.Kind.Challenges, Edge.Kind.Updates), alpha.citekey))
    )

  test("a reason stored in the other direction still sets a pair aside; a blank one does not"):
    val reversed = reason.modify(_.src).setTo(beta.citekey).modify(_.dst).setTo(gamma.citekey)
    val blank = reason.modify(_.text).setTo(Article.Rationale("  "))
    assertEquals(
      Critique.checklist(units, Vector(refutes), Vector(reversed), known).map(_.state),
      Vector(Critique.State.Reasoned)
    )
    assertEquals(
      Critique.checklist(units, Vector(refutes), Vector(blank), known).map(_.state),
      Vector(Critique.State.Open)
    )

  test("a side the body never cites is uncited with no mentions; a source the library lacks has no title or year"):
    val absent = Citekey("zrnone2000_x")
    val critic = challenges.modify(_.from).setTo(absent)
    assertEquals(
      Critique.checklist(units, Vector(critic), Vector.empty, known).map(_.src),
      Vector(Critique.Side(absent, None, None, Critique.Citing.Uncited, Critique.Mentions(0)))
    )

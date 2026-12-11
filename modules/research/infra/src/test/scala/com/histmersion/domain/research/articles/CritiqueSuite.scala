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

  private def sided(citekey: Citekey, citing: Critique.Citing, mentions: Critique.Mentions): Critique.Side =
    Critique.Side(citekey, title = None, year = None, citing = citing, mentions = mentions)

  private def ruled(
      critic: Citekey,
      kind: Edge.Kind,
      criticised: Citekey,
      citing: (Critique.Citing, Critique.Citing),
      mentions: Critique.Mentions,
      state: Critique.State
  ): Critique =
    val (src, dst) = citing
    def counted(side: Critique.Citing): Critique.Mentions = side match
      case Critique.Citing.Cited   => mentions
      case Critique.Citing.Uncited => Critique.Mentions(0)
    Critique(
      src = sided(critic, src, counted(src)),
      kinds = Vector(kind),
      dst = sided(criticised, dst, counted(dst)),
      state = state,
      reason = None
    )

  private def uncitedCritic: (Critique.Citing, Critique.Citing) = (Critique.Citing.Uncited, Critique.Citing.Cited)
  private def bothCited: (Critique.Citing, Critique.Citing) = (Critique.Citing.Cited, Critique.Citing.Cited)
  private def uncitedTarget: (Critique.Citing, Critique.Citing) = (Critique.Citing.Cited, Critique.Citing.Uncited)

  test("ranked: open pairs only, an uncited critic of a cited work first, refutes before challenges, more mentions"):
    val one = Critique.Mentions(1)
    val pairs = Vector(
      ruled(Citekey("c1"), Edge.Kind.Updates, Citekey("d1"), uncitedCritic, Critique.Mentions(9), Critique.State.Open),
      ruled(Citekey("c2"), Edge.Kind.Challenges, Citekey("d2"), uncitedTarget, one, Critique.State.Open),
      ruled(Citekey("c3"), Edge.Kind.Challenges, Citekey("d3"), uncitedCritic, one, Critique.State.Open),
      ruled(
        Citekey("c4"),
        Edge.Kind.Challenges,
        Citekey("d4"),
        uncitedCritic,
        Critique.Mentions(5),
        Critique.State.Open
      ),
      ruled(Citekey("c5"), Edge.Kind.Refutes, Citekey("d5"), bothCited, one, Critique.State.Open),
      ruled(Citekey("c6"), Edge.Kind.Refutes, Citekey("d6"), uncitedCritic, one, Critique.State.Open),
      ruled(Citekey("c7"), Edge.Kind.Refutes, Citekey("d7"), uncitedCritic, one, Critique.State.Addressed)
    )
    assertEquals(
      Critique.ranked(pairs).map(_.src.citekey),
      Vector(Citekey("c6"), Citekey("c4"), Citekey("c3"), Citekey("c1"), Citekey("c5"), Citekey("c2"))
    )

  test("criticised: the target of challenges, refutes and updates, the source of superseded_by"):
    val one = Critique.Mentions(1)
    val challenged =
      ruled(Citekey("c1"), Edge.Kind.Challenges, Citekey("d1"), uncitedCritic, one, Critique.State.Open)
    assertEquals((challenged.criticised.citekey, challenged.critic.citekey), (Citekey("d1"), Citekey("c1")))
    val superseded =
      ruled(Citekey("old1"), Edge.Kind.SupersededBy, Citekey("new1"), uncitedCritic, one, Critique.State.Open)
    assertEquals((superseded.criticised.citekey, superseded.critic.citekey), (Citekey("old1"), Citekey("new1")))
    assertEquals(Critique.bearing(Vector(challenged, superseded)), Vector(challenged))

  test("bearing: open pairs on a cited work, ranked, once per two sources whichever the direction"):
    val one = Critique.Mentions(1)
    val refuted = ruled(Citekey("a1"), Edge.Kind.Refutes, Citekey("b1"), bothCited, one, Critique.State.Open)
    val answered = ruled(Citekey("b1"), Edge.Kind.Challenges, Citekey("a1"), bothCited, one, Critique.State.Open)
    val background = ruled(Citekey("c2"), Edge.Kind.Challenges, Citekey("d2"), uncitedTarget, one, Critique.State.Open)
    val addressed = ruled(Citekey("e3"), Edge.Kind.Refutes, Citekey("f3"), bothCited, one, Critique.State.Addressed)
    assertEquals(Critique.bearing(Vector(background, answered, addressed, refuted)), Vector(refuted))
    assertEquals(Critique.find(Vector(background, refuted), Citekey("b1"), Citekey("a1")), Some(refuted))
    assertEquals(Critique.find(Vector(background, refuted), Citekey("a1"), Citekey("d2")), None)

  test("a side the body never cites is uncited with no mentions; a source the library lacks has no title or year"):
    val absent = Citekey("zrnone2000_x")
    val critic = challenges.modify(_.from).setTo(absent)
    assertEquals(
      Critique.checklist(units, Vector(critic), Vector.empty, known).map(_.src),
      Vector(Critique.Side(absent, None, None, Critique.Citing.Uncited, Critique.Mentions(0)))
    )

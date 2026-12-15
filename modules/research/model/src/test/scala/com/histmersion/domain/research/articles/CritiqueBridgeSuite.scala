package com.histmersion
package domain.research.articles

import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.citations.{Cited, Edge}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

final class CritiqueBridgeSuite extends FunSuite:
  private object Text extends Newtype[String, Pure]:
    def of(text: String): T = carry(text)

  private def alpha: Citekey = Citekey("zralpha2000_a")
  private def beta: Citekey = Citekey("zrbeta2001_b")
  private def gamma: Citekey = Citekey("zrgamma1975_c")
  private def delta: Citekey = Citekey("zrdelta1980_d")
  private def eps: Citekey = Citekey("zreps1999_e")

  private def link(from: Citekey, kind: Edge.Kind, to: Citekey): Cited.Graph.Link =
    Cited.Graph.Link(from = from, to = to, kind = kind)

  private def reference(
      units: Vector[Set[Citekey]],
      edges: Vector[Cited.Graph.Link],
      reasons: Vector[Critique.Reason]
  ): Vector[(Citekey, Vector[Edge.Kind], Citekey, Critique.State, Option[Critique.Reason])] =
    val cited = units.flatten.toSet
    val relevant = edges.filter(edge =>
      Critique.kinds.contains(edge.kind) && edge.from != edge.to && (cited(edge.from) || cited(edge.to))
    )
    relevant
      .map(edge => (edge.from, edge.to))
      .distinct
      .sorted
      .map { (src, dst) =>
        val grouped = relevant.filter(edge => edge.from == src && edge.to == dst)
        val stored =
          reasons.find(reason => reason.pairs(one = src, other = dst) && Article.Rationale.stated(reason.text))
        val state =
          if units.exists(unit => unit(src) && unit(dst)) then Critique.State.Addressed
          else if stored.isDefined then Critique.State.Reasoned
          else Critique.State.Open
        (src, Critique.kinds.filter(kind => grouped.exists(_.kind == kind)), dst, state, stored)
      }

  private def shipped(
      units: Vector[Set[Citekey]],
      edges: Vector[Cited.Graph.Link],
      reasons: Vector[Critique.Reason]
  ): Vector[(Citekey, Vector[Edge.Kind], Citekey, Critique.State, Option[Critique.Reason])] =
    Critique
      .checklist(units, edges, reasons, Map.empty)
      .map(pair => (pair.src.citekey, pair.kinds, pair.dst.citekey, pair.state, pair.reason))

  private def subsets[A](items: Vector[A], most: Int): Vector[Vector[A]] =
    (0 to most).toVector.flatMap(size => items.combinations(size).toVector)

  test("the checklist is the reference model's on every small input: duplicates, self, reciprocal, many kinds"):
    val works = Vector(alpha, beta, gamma)
    val kinds = Vector(Edge.Kind.Challenges, Edge.Kind.SupersededBy, Edge.Kind.References)
    val candidates =
      for
        from <- works
        to <- works
        kind <- kinds
      yield link(from = from, kind = kind, to = to)
    val edgeSets = subsets(candidates, 2) ++ candidates.map(edge => Vector(edge, edge)) ++ Vector(
      Vector(
        link(from = beta, kind = Edge.Kind.Challenges, to = alpha),
        link(from = alpha, kind = Edge.Kind.Refutes, to = beta),
        link(from = beta, kind = Edge.Kind.Updates, to = alpha),
        link(from = gamma, kind = Edge.Kind.SupersededBy, to = alpha)
      )
    )
    val unitSets = subsets(works.toSet.subsets().toVector, 2)
    def reason(src: Citekey, dst: Citekey, text: Article.Rationale): Critique.Reason =
      Critique.Reason(slug = Slug("zr_walls"), src = src, dst = dst, text = text, by = Critique.Setter.person)
    val reasonSets = Vector(
      Vector.empty,
      Vector(reason(src = beta, dst = alpha, text = Article.Rationale("Not about the walls."))),
      Vector(reason(src = alpha, dst = beta, text = Article.Rationale("Either way round."))),
      Vector(reason(src = beta, dst = alpha, text = Article.Rationale("   ")))
    )
    val compared =
      for
        edges <- edgeSets
        units <- unitSets
        reasons <- reasonSets
      yield
        assertEquals(shipped(units, edges, reasons), reference(units, edges, reasons), (units, edges, reasons))
        1
    assert(compared.sum > 50_000, compared.sum)

  private def name(text: String): Pairing.Name = Pairing.Name.lift.carried(Text.of(text))

  private def works: Map[Citekey, Pairing.Work] = Map(
    alpha -> Pairing.Work(alpha, Vector(name("Alpha")), Some(Year(2000L))),
    beta -> Pairing.Work(beta, Vector(name("Beta")), Some(Year(2001L))),
    gamma -> Pairing.Work(gamma, Vector(name("Gamma")), Some(Year(1975L))),
    delta -> Pairing.Work(delta, Vector(name("Gamma"), name("Delta")), Some(Year(1980L))),
    eps -> Pairing.Work(eps, Vector(name("Eps")), Some(Year(1999L)))
  )

  final private case class Candidate(
      critic: Citekey,
      partner: Citekey,
      links: Vector[Cited.Graph.Link],
      name: Pairing.Name,
      mention: Pairing.Mention
  )

  private def referencePairing(
      body: Article.Body,
      resolve: Article.Target -> Option[Citekey],
      edges: Vector[Cited.Graph.Link]
  ): Vector[Pairing.Hit] =
    val disagreeing = edges.filter(edge => Critique.kinds.contains(edge.kind) && edge.from != edge.to)
    val paragraphs = body.paragraphs
    val citedAnywhere = paragraphs.flatMap(_.text.targets.flatMap(resolve)).toSet
    paragraphs.flatMap { paragraph =>
      val cited = paragraph.text.targets.flatMap(resolve).distinct
      val prose = Pairing.Prose.read(paragraph.text)
      val touching = cited
        .flatMap(critic =>
          disagreeing
            .filter(edge => edge.from == critic || edge.to == critic)
            .map(edge => (critic, if edge.from == critic then edge.to else edge.from, edge))
        )
        .filterNot((_, partner, _) => cited.contains(partner))
      val partners = touching
        .map((critic, partner, _) => (critic, partner))
        .distinct
        .sorted
        .map((critic, partner) =>
          (critic, partner, touching.filter((one, other, _) => one == critic && other == partner).map(_._3))
        )
      val citedNames = cited.flatMap(works.get).flatMap(_.names).toSet
      val candidates = partners.flatMap { (critic, partner, links) =>
        works.get(partner).toVector.flatMap { work =>
          work.names
            .flatMap(name =>
              Pairing.Prose
                .mention(prose, name, work.year)
                .filterNot(_ == Pairing.Mention.Conflict)
                .map(mention => Candidate(critic = critic, partner = partner, links, name, mention))
            )
            .headOption
        }
      }
      candidates.map(_.partner).distinct.sorted.flatMap { partner =>
        val found = candidates.filter(_.partner == partner)
        found.headOption.map { first =>
          val shared = candidates.filter(_.name == first.name).map(_.partner).distinct.size > 1 ||
            citedNames.contains(first.name)
          val mechanical = citedAnywhere.contains(partner) && (first.mention == Pairing.Mention.Strong || !shared)
          Pairing.Hit(
            paragraph = paragraph,
            where = Pairing.Prose.where(prose),
            cited = first.critic,
            missing = partner,
            edges = found.flatMap(_.links).distinct,
            named = first.name,
            fix = if mechanical then Pairing.Fix.Mechanical else Pairing.Fix.Judged
          )
        }
      }
    }

  private def resolving(target: Article.Target): Option[Citekey] =
    target.citekey.map(citekey => if citekey == Citekey("zralpha") then alpha else citekey)

  test("the repairs are the reference model's: shared names, ties, aliases, several partners, empty inputs"):
    val candidates = Vector(
      link(from = gamma, kind = Edge.Kind.Challenges, to = alpha),
      link(from = delta, kind = Edge.Kind.Refutes, to = alpha),
      link(from = eps, kind = Edge.Kind.Updates, to = beta),
      link(from = alpha, kind = Edge.Kind.SupersededBy, to = eps),
      link(from = beta, kind = Edge.Kind.Challenges, to = gamma),
      link(from = alpha, kind = Edge.Kind.Challenges, to = alpha),
      link(from = gamma, kind = Edge.Kind.References, to = alpha),
      link(from = alpha, kind = Edge.Kind.Challenges, to = gamma)
    )
    val bodies = Vector(
      "",
      "No citation at all, Gamma (1975) says.",
      "Alpha holds it [[zralpha2000_a]], as Gamma (1975) disputes.",
      "Alpha holds it [[zralpha]], as Gamma (1980) disputes.",
      "Alpha [[zralpha2000_a]] and Beta [[zrbeta2001_b]]: Gamma and Eps answer.",
      "Alpha [[zralpha2000_a]], Gamma 1975 and Gamma 1980 disagree.\n\nGamma [[zrgamma1975_c]] elsewhere.",
      "Beta [[zrbeta2001_b]], said Eps 1999.\n\nEps [[zreps1999_e]] and Delta [[zrdelta1980_d]].",
      "Alpha [[zralpha2000_a]] and Gamma [[zrgamma1975_c]] together; Delta disagrees.\n\n- a list item [[zrbeta2001_b]] Eps",
      "Gamma 1975 [[zralpha2000_a]] and Delta [[zralpha2000_a]].\n\nAlpha [[zrdelta1980_d]] cited."
    ).map(text => Article.Body.lift.carried(Text.of(text)))
    val compared =
      for
        edges <- subsets(candidates, candidates.size)
        body <- bodies
      yield
        val shipped = Pairing.of(body, resolving, edges, works).hits
        assertEquals(shipped, referencePairing(body, resolving, edges), (body, edges))
        shipped.size
    assert(compared.size == 256 * bodies.size, compared.size)
    assert(compared.sum > 1_000, compared.sum)

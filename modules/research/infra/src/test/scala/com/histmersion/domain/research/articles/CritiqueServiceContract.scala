package com.histmersion
package domain.research.articles

import domain.library.Citekey
import domain.library.citations.Edge
import domain.library.sources.Source

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

abstract class CritiqueServiceContract extends FunSuite:
  import CoverageWorld.*

  protected def withService[A](research: ResearchState, renamed: Map[Citekey, Citekey])(use: CritiqueService => A): A

  private def research(reasons: Vector[Critique.Reason]): ResearchState =
    ResearchState(
      articles = Map(walls.slug -> walls),
      aliases = Map.empty,
      links = Set.empty,
      critiques = reasons,
      versions = Vector.empty,
      issued = None
    )

  private def cited(source: Source): Critique.Side =
    Critique.Side(source.citekey, Some(source.title), source.year, Critique.Citing.Cited, Critique.Mentions(1))

  private def checklist(reasoned: Critique.State): Vector[Critique] = Vector(
    Critique(
      src = cited(beta),
      kinds = Vector(Edge.Kind.Challenges),
      dst = cited(alpha),
      state = Critique.State.Addressed,
      reason = None
    ),
    Critique(
      src = cited(gamma),
      kinds = Vector(Edge.Kind.SupersededBy),
      dst = cited(alpha),
      state = Critique.State.Open,
      reason = None
    ),
    Critique(
      src = cited(gamma),
      kinds = Vector(Edge.Kind.Refutes),
      dst = cited(beta),
      state = reasoned,
      reason = Option.when(reasoned == Critique.State.Reasoned)(reason)
    )
  )

  test("the checklist with no filter recorded is the one coverage shows; its bearing pair is the open one"):
    withService(research(Vector(reason)), Map.empty) { critiques =>
      val found = critiques.checklist(walls.modify(_.filter).setTo(None))
      assertEquals(found, Right(checklist(Critique.State.Reasoned)))
      assertEquals(
        found.map(Critique.bearing),
        Right(Vector(checklist(Critique.State.Reasoned)(1)))
      )
    }

  test("a citation through a former citekey or a unique short form counts as citing the work"):
    withService(research(Vector.empty), Map(Citekey("zrgamma1970_kings") -> gamma.citekey)) { critiques =>
      val aliased = walls
        .modify(_.body)
        .setTo(
          Article.Body(
            "Walls [[zralpha1990_walls]] were challenged [[ZRBETA2001]].\n\nKings [[zrgamma1970_kings]].\n\n[[zr]] names nothing."
          )
        )
      assertEquals(critiques.checklist(aliased), Right(checklist(Critique.State.Open)))
    }

  private def unpaired: Article = walls
    .modify(_.body)
    .setTo(
      Article.Body(
        "Walls [[zralpha1990_walls]].\n\nThe harbour traded tin which Zrauthor (1975) disputes. [[zrbeta2001_harbour]]"
      )
    )

  test("a paragraph naming a shared author beside the right year, the work cited nowhere else: judged, never written"):
    withService(research(Vector.empty), Map.empty) { critiques =>
      val found = critiques.pairing(unpaired)
      assertEquals(
        found.map(_.hits.map(hit => (hit.cited, hit.missing, hit.edges, hit.named, hit.fix))),
        Right(Vector((beta.citekey, gamma.citekey, Vector(refutes), Pairing.Name("Zrauthor"), Pairing.Fix.Judged)))
      )
      assertEquals(
        found.map(_.hits.map(_.where)),
        Right(Vector(Pairing.Where("The harbour traded tin which Zrauthor (1975) disputes.")))
      )
      assertEquals(found.map(_.repaired(unpaired.body).applied), Right(Vector.empty))
    }

  test("the same paragraph once the work is cited elsewhere: mechanical, and the repair addresses the pair"):
    withService(research(Vector.empty), Map.empty) { critiques =>
      val elsewhere = unpaired
        .modify(_.body)
        .setTo(Article.Body.joined(Vector(unpaired.body, Article.Body("\n\nKings [[zrgamma1975_kings]]."))))
      val repair = critiques.pairing(elsewhere).map(_.repaired(elsewhere.body))
      assertEquals(
        repair.map(_.applied.map(hit => (hit.missing, hit.fix))),
        Right(Vector((gamma.citekey, Pairing.Fix.Mechanical)))
      )
      assertEquals(
        repair.map(_.body),
        Right(
          Article.Body(
            "Walls [[zralpha1990_walls]].\n\nThe harbour traded tin which Zrauthor (1975) disputes. [[zrbeta2001_harbour]] [[zrgamma1975_kings]]\n\nKings [[zrgamma1975_kings]]."
          )
        )
      )
      val repaired = repair.map(written => elsewhere.modify(_.body).setTo(written.body))
      assertEquals(
        repaired
          .flatMap(critiques.checklist)
          .map(found => Critique.find(found, one = gamma.citekey, other = beta.citekey).map(_.state)),
        Right(Some(Critique.State.Addressed))
      )
      assertEquals(repaired.flatMap(critiques.pairing).map(_.hits), Right(Vector.empty))
    }

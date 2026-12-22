package com.histmersion
package domain.research.articles

import domain.catalogue.events.Event
import domain.library.citations.Edge
import domain.library.search.Search
import domain.library.sources.Source
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

abstract class CoverageServiceContract extends FunSuite:
  import CoverageWorld.*

  protected def withService[A](research: ResearchState, most: Search.Selection.Most)(
      use: CoverageService => A
  ): A

  protected def site(articles: ArticleService, most: Search.Selection.Most): CoverageService.Site =
    coverageSite(articles, most, renamed = Map.empty)

  private def research: ResearchState =
    ResearchState(
      articles = Map(walls.slug -> walls),
      aliases = Map.empty,
      links = Set.empty,
      critiques = Vector(reason),
      versions = Vector.empty,
      issued = None
    )

  private def cited(source: Source): Critique.Side =
    Critique.Side(source.citekey, Some(source.title), source.year, Critique.Citing.Cited, Critique.Mentions(1))

  test("an article's coverage: the filter's sources against its citations, searches, edges and checklist"):
    withService(research, Search.Selection.Most(1000)) { coverage =>
      assertEquals(
        coverage.of(walls),
        Right(
          Some(
            Coverage(
              slug = walls.slug,
              filter = filter,
              total = Coverage.Count(4),
              checked = Coverage.Count(4),
              cited = Vector(alpha, beta, gamma),
              notUsed = Vector(Coverage.Entry(delta, Some(Article.Rationale("Region-wide; no walls.")))),
              citedOutside = Vector(eps.citekey),
              statuses = Vector(
                Coverage.Tally(Source.Status.Current, Coverage.Count(2)),
                Coverage.Tally(Source.Status.Contested, Coverage.Count(1)),
                Coverage.Tally(Source.Status.Superseded, Coverage.Count(1))
              ),
              edges = Vector(challenges, refutes, superseded),
              searches = Vector(
                Coverage
                  .Search(Article.Filter.Query("harbour"), Coverage.Count(2), Vector(alpha.citekey, beta.citekey)),
                Coverage.Search(Article.Filter.Query("kings of zrland"), Coverage.Count(1), Vector(gamma.citekey))
              ),
              reasons = walls.reasons.toVector.sortBy(_._1).map(Coverage.Reason.apply),
              drift = Vector(
                Coverage.Drift(Coverage.Drift.Kind.ReasonForCited, Vector(Article.Target("zrgamma1975_kings"))),
                Coverage.Drift(Coverage.Drift.Kind.ReasonOutside, Vector(Article.Target("zrzeta2000_gone")))
              ),
              critiques = Vector(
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
                  state = Critique.State.Reasoned,
                  reason = Some(reason)
                )
              )
            )
          )
        )
      )
    }

  test("event leads are asked for every source the coverage names, over the filter's period, against the body"):
    withService(research, Search.Selection.Most(1000)) { coverage =>
      val covered = coverage.of(walls).toOption.flatten.getOrElse(fail("no coverage"))
      val asked = Coverage.Nearby.asked(covered, walls.body)
      assertEquals(
        asked.citekeys.toSet,
        Set(alpha, beta, gamma, delta, eps).map(source => Event.Citekey.lift.carried(source.citekey))
      )
      assertEquals(asked.citekeys.distinct, asked.citekeys)
      assertEquals(
        asked.period,
        for
          from <- walls.filter.flatMap(_.from)
          to <- walls.filter.flatMap(_.to)
        yield Event.Lead.Nearby.Period(start = from, end = to)
      )
      assertEquals(asked.text, Event.Lead.Nearby.Text.lift.carried(walls.body))
      val open = covered.modify(_.filter.to).setTo(None)
      assertEquals(Coverage.Nearby.asked(open, walls.body).period, None)
      assertEquals(Coverage.Nearby.none.events(asked), Right(Vector.empty))
    }

  test("an article that records no filter has no coverage"):
    withService(research, Search.Selection.Most(1000)) { coverage =>
      assertEquals(coverage.of(walls.modify(_.filter).setTo(None)), Right(None))
    }

  test("the cap bounds the sources read, never the counts"):
    withService(research, Search.Selection.Most(2)) { coverage =>
      val found = coverage.of(walls).map(_.map(covered => (covered.total, covered.checked, covered.cited)))
      assertEquals(found, Right(Some((Coverage.Count(4), Coverage.Count(2), Vector(alpha, beta)))))
    }

  test("a stored filter naming an impossible status is refused"):
    withService(research, Search.Selection.Most(1000)) { coverage =>
      val broken = walls.modify(_.filter).setTo(Some(filter.modify(_.status).setTo(Vector(Article.Filter.Status("x")))))
      assertEquals(
        coverage.of(broken),
        Left(NonEmptyVector.one(Coverage.Problem.UnknownStatus(walls.slug, Article.Filter.Status("x"))))
      )
    }

  test("a hand-written Not used section cites nothing, and a body citing nothing has an empty checklist"):
    withService(research, Search.Selection.Most(1000)) { coverage =>
      val bare =
        walls.modify(_.body).setTo(Article.Body("## Not used\n\n[[zralpha1990_walls]] and [[zrbeta2001_harbour]]"))
      val found = coverage.of(bare).map(_.map(covered => (covered.cited, covered.edges, covered.critiques)))
      assertEquals(found, Right(Some((Vector.empty, Vector.empty, Vector.empty))))
      assertEquals(coverage.of(bare).map(_.map(_.total)), Right(Some(Coverage.Count(4))))
    }

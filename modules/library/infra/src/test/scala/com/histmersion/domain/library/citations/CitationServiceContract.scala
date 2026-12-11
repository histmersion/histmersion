package com.histmersion.domain.library.citations

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.time.Year
import com.histmersion.domain.library.{Citekey, LibraryState}
import com.histmersion.domain.library.sources.{Samples, SourceService}
import hearth.kindlings.optics.syntax.*
import munit.FunSuite

abstract class CitationServiceContract extends FunSuite:
  protected def withService[A](seeded: LibraryState)(use: CitationService => A): A

  protected def site(sources: SourceService): CitationService.Site = CitationService.Site(
    sources = sources,
    articles = Articles.Known(Map(Edge.Name("zq_article") -> Articles.Title("Zq walls"))),
    depth = Cited.Graph.Depth(2),
    deepest = Cited.Graph.Depth(4)
  )

  private def tell = Samples.tell.citekey
  private def cove = Samples.cove.citekey
  private def bare = Samples.bare.citekey
  private def by: Creator = Creator.Unknown(job = None)
  private def at: Option[Edge.Time] = Some(Edge.Time.lift.carried(Samples.Moment.at("2026-12-04T10:00:00Z")))

  protected def library: LibraryState = LibraryState(
    sources = Map(tell -> Samples.tell, cove -> Samples.cove, bare -> Samples.bare),
    renamed = Map(Citekey("zqalpha1989_walls") -> tell),
    bodies = Map.empty,
    scans = Map.empty,
    edges = Vector(
      Edge(from = cove, to = tell, kind = Edge.Kind.Refutes, creator = by, created = at),
      Edge(from = tell, to = cove, kind = Edge.Kind.References, creator = by, created = at),
      Edge(from = bare, to = tell, kind = Edge.Kind.Cites, creator = by, created = at)
    ),
    unresolved = Vector(
      Edge.Unresolved(from = tell, to = Edge.Name("zq_article"), kind = Edge.Kind.References, creator = by),
      Edge.Unresolved(from = tell, to = Edge.Name("zqgamma1975"), kind = Edge.Kind.Challenges, creator = by)
    ),
    findings = Vector.empty
  )

  private def listed(citekey: Citekey): Neighbor.Other =
    val source = library.sources(citekey)
    Neighbor.Other.Listed(citekey = source.citekey, title = source.title, status = source.status)

  private def cited(citekey: Citekey): Cited = Cited.of(library.sources(citekey))

  test("a source's neighbors: in before out, by kind, then by the other's name; an article's title is its port's"):
    withService(library) { citations =>
      assertEquals(
        citations.neighbors(Citekey("zqalpha1989_walls"), Set.empty),
        Right(
          Vector(
            Neighbor(Neighbor.Direction.In, Edge.Kind.Cites, listed(bare), by, at),
            Neighbor(Neighbor.Direction.In, Edge.Kind.Refutes, listed(cove), by, at),
            Neighbor(
              Neighbor.Direction.Out,
              Edge.Kind.Challenges,
              Neighbor.Other.Unresolved(Edge.Name("zqgamma1975")),
              by,
              None
            ),
            Neighbor(
              Neighbor.Direction.Out,
              Edge.Kind.References,
              Neighbor.Other.Written(Edge.Name("zq_article"), Articles.Title("Zq walls")),
              by,
              None
            ),
            Neighbor(Neighbor.Direction.Out, Edge.Kind.References, listed(cove), by, at)
          )
        )
      )
    }

  test("neighbors of the kinds asked for only; a citekey no source has has none"):
    withService(library) { citations =>
      assertEquals(
        citations.neighbors(tell, Set(Edge.Kind.Refutes)).map(_.map(_.other)),
        Right(Vector(listed(cove)))
      )
      assertEquals(citations.neighbors(Citekey("zqnobody1900_y"), Set.empty), Right(Vector.empty))
    }

  test("the graph walks to the default depth: each source once, at the step it was reached, links between them"):
    withService(library) { citations =>
      assertEquals(
        citations.graph(tell, None),
        Right(
          Cited.Graph(
            root = tell,
            depth = Cited.Graph.Depth(2),
            nodes = Vector(
              Cited.Graph.Node(cited(tell), Cited.Graph.Depth(0)),
              Cited.Graph.Node(cited(cove), Cited.Graph.Depth(1)),
              Cited.Graph.Node(cited(bare), Cited.Graph.Depth(1))
            ),
            links = Vector(
              Cited.Graph.Link(from = tell, to = cove, kind = Edge.Kind.References),
              Cited.Graph.Link(from = cove, to = tell, kind = Edge.Kind.Refutes),
              Cited.Graph.Link(from = bare, to = tell, kind = Edge.Kind.Cites)
            )
          )
        )
      )
    }

  test("the graph's depth is the one asked for, never past the deepest setting"):
    withService(library) { citations =>
      assertEquals(
        citations.graph(tell, Some(Cited.Graph.Depth(0))).map(graph => (graph.nodes.size, graph.links)),
        Right((1, Vector.empty))
      )
      assertEquals(citations.graph(tell, Some(Cited.Graph.Depth(9))).map(_.depth), Right(Cited.Graph.Depth(4)))
    }

  test("contradictions: each disagreeing edge from both sides, by citekey; one source's own; the other's year"):
    withService(library) { citations =>
      val fromTell =
        Contradiction(cited(tell), Some(Contradiction.Side(Neighbor.Direction.In, Edge.Kind.Refutes, cited(cove))))
      val fromCove =
        Contradiction(cited(cove), Some(Contradiction.Side(Neighbor.Direction.Out, Edge.Kind.Refutes, cited(tell))))
      assertEquals(
        citations.contradictions(Contradiction.Asked(about = None, since = None)),
        Right(Vector(fromTell, fromCove))
      )
      assertEquals(
        citations.contradictions(Contradiction.Asked(about = Some(tell), since = None)),
        Right(Vector(fromTell))
      )
      assertEquals(
        citations.contradictions(Contradiction.Asked(about = None, since = Some(Year(2000L)))),
        Right(Vector(fromTell))
      )
    }

  test("a disputed source no disagreeing edge touches is listed on its own"):
    val disputed = Samples.only(Samples.tell)
    withService(disputed) { citations =>
      assertEquals(
        citations.contradictions(Contradiction.Asked(about = None, since = None)),
        Right(Vector(Contradiction(Cited.of(Samples.tell), None)))
      )
    }

  test("the disagreeing edges touching any asked source, either end, in link order; no other kind"):
    withService(library) { citations =>
      val refutes = Cited.Graph.Link(from = cove, to = tell, kind = Edge.Kind.Refutes)
      assertEquals(citations.disagreeing(Set(tell)), Right(Vector(refutes)))
      assertEquals(citations.disagreeing(Set(cove, bare)), Right(Vector(refutes)))
      assertEquals(citations.disagreeing(Set(bare)), Right(Vector.empty))
      assertEquals(citations.disagreeing(Set.empty), Right(Vector.empty))
    }
    val more = library
      .modify(_.edges)
      .using(_ :+ Edge(from = bare, to = cove, kind = Edge.Kind.SupersededBy, creator = by, created = at))
    withService(more) { citations =>
      assertEquals(
        citations.disagreeing(Set(cove)),
        Right(
          Vector(
            Cited.Graph.Link(from = cove, to = tell, kind = Edge.Kind.Refutes),
            Cited.Graph.Link(from = bare, to = cove, kind = Edge.Kind.SupersededBy)
          )
        )
      )
    }

  test("an article's title by its name, from the port; a name no article has is left out"):
    withService(library) { citations =>
      assertEquals(
        citations.articles(Set(Edge.Name("zq_article"), Edge.Name("zqgamma1975"))),
        Right(Map(Edge.Name("zq_article") -> Articles.Title("Zq walls")))
      )
    }

package com.histmersion.domain.library.citations

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.sources.Source
import com.histmersion.util.nonempty.NonEmptyVector
import java.time.{Clock, Instant, ZoneOffset}
import munit.FunSuite

final class EdgeSuite extends FunSuite:
  private def tell: Citekey = Citekey("zqalpha1990_tell")
  private def cove: Citekey = Citekey("zqbeta2001_cove")
  private def manual: Creator = Creator.Manual(Creator.Part.Unrecorded)
  private def robot: Creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Cli))
  private def at: Edge.Time =
    Edge.Time.lift.carried(Source.Time.of(Clock.fixed(Instant.parse("2026-12-05T10:00:00Z"), ZoneOffset.UTC)))

  test("rewiring keeps an unchanged edge as stored, adds the new, drops the removed and leaves other sources alone"):
    val other = Citekey("zqgamma2010_road")
    val stored = Vector(
      Edge(from = tell, to = cove, kind = Edge.Kind.Cites, creator = manual, created = Some(at)),
      Edge(from = tell, to = other, kind = Edge.Kind.Refutes, creator = manual, created = Some(at)),
      Edge(from = cove, to = tell, kind = Edge.Kind.Cites, creator = manual, created = Some(at))
    )
    val wired = Edge.Wired(
      resolved = Vector(
        Edge(from = tell, to = cove, kind = Edge.Kind.Cites, creator = robot, created = None),
        Edge(from = tell, to = cove, kind = Edge.Kind.Confirms, creator = robot, created = None)
      ),
      parked = Vector(Edge.Unresolved(from = tell, to = Edge.Name("zqlater"), kind = Edge.Kind.Cites, creator = robot))
    )
    assertEquals(
      wired.resolvedOver(stored, tell),
      Vector(
        stored(0),
        stored(2),
        Edge(from = tell, to = cove, kind = Edge.Kind.Confirms, creator = robot, created = None)
      )
    )
    val waiting =
      Vector(Edge.Unresolved(from = tell, to = Edge.Name("zqlater"), kind = Edge.Kind.Cites, creator = manual))
    assertEquals(wired.parkedOver(waiting, tell), waiting)
    assertEquals(Edge.Wired.none.resolvedOver(stored, tell), Vector(stored(2)))

  test("a name is trimmed; a blank one is absent; its target is its trimmed lower-case citekey, if it is one"):
    assertEquals(Edge.Name(" zqbeta2001_cove ").trimmed, Edge.Name("zqbeta2001_cove"))
    assertEquals(Edge.Name("  ").present, None)
    assertEquals(Edge.Name(" Zq_X ").present, Some(Edge.Name("Zq_X")))
    assertEquals(Edge.Name(" ZqBeta2001_cove ").target, Some(cove))
    assertEquals(Edge.Name("ZqBeta2001_cove").citekey, None)
    assertEquals(Edge.Name("Bad Key").target, None)

  test("an input whose src names a source not accepted is stored on that source: every such input is refused"):
    val inputs = Vector(
      Edge.Input(to = Edge.Name("zqbeta2001_cove"), kind = Edge.Kind.References, from = Some(Edge.Name("zqgamma"))),
      Edge.Input(to = Edge.Name("zq_article"), kind = Edge.Kind.Cites, from = Some(Edge.Name.of(tell))),
      Edge.Input(to = Edge.Name("zqdelta"), kind = Edge.Kind.Refutes, from = Some(Edge.Name("zqother")))
    )
    assertEquals(
      Edge.Input.outgoing(accepted = Set(Edge.Name.of(tell)), inputs = inputs, part = Edge.Part.Added),
      Left(
        NonEmptyVector.of(
          Edge.Problem.StoredOn(
            from = Edge.Name("zqgamma"),
            to = Edge.Name("zqbeta2001_cove"),
            kind = Edge.Kind.References,
            part = Edge.Part.Added
          ),
          Edge.Problem.StoredOn(
            from = Edge.Name("zqother"),
            to = Edge.Name("zqdelta"),
            kind = Edge.Kind.Refutes,
            part = Edge.Part.Added
          )
        )
      )
    )
    assertEquals(
      Edge.Input.outgoing(accepted = Set(Edge.Name.of(tell)), inputs = inputs.slice(1, 2), part = Edge.Part.Added),
      Right(Vector(Edge.Outgoing(Edge.Name("zq_article"), Edge.Kind.Cites)))
    )

  test("outgoing edges to the source itself are refused; the rest are kept once each, in order"):
    val wanted = Vector(
      Edge.Outgoing(Edge.Name.of(cove), Edge.Kind.References),
      Edge.Outgoing(Edge.Name("zq_article"), Edge.Kind.Cites),
      Edge.Outgoing(Edge.Name.of(cove), Edge.Kind.References)
    )
    assertEquals(
      Edge.Outgoing.distinct(tell, Set(Edge.Name.of(tell)), wanted),
      Right(wanted.take(2))
    )
    assertEquals(
      Edge.Outgoing.distinct(
        tell,
        Set(Edge.Name.of(tell), Edge.Name("zqalpha1989_walls")),
        wanted :+
          Edge.Outgoing(Edge.Name("zqalpha1989_walls"), Edge.Kind.Updates)
      ),
      Left(NonEmptyVector.one(Edge.Problem.ToItself(tell)))
    )

  test("an edge to a known name is stored to its source; one to an unknown name is parked, each once"):
    val outgoing = Vector(
      Edge.Outgoing(Edge.Name("zqbeta2001_cove"), Edge.Kind.References),
      Edge.Outgoing(Edge.Name("zqbeta2001_harbour"), Edge.Kind.References),
      Edge.Outgoing(Edge.Name("zq_article"), Edge.Kind.Cites),
      Edge.Outgoing(Edge.Name("Not A Key"), Edge.Kind.Cites)
    )
    val known = Map(cove -> cove, Citekey("zqbeta2001_harbour") -> cove)
    val wired = Edge.Wired.settled(from = tell, outgoing = outgoing, known = known, creator = manual, at = at)
    assertEquals(
      wired.resolved,
      Vector(Edge(from = tell, to = cove, kind = Edge.Kind.References, creator = manual, created = Some(at)))
    )
    assertEquals(
      wired.parked,
      Vector(
        Edge.Unresolved(from = tell, to = Edge.Name("zq_article"), kind = Edge.Kind.Cites, creator = manual),
        Edge.Unresolved(from = tell, to = Edge.Name("Not A Key"), kind = Edge.Kind.Cites, creator = manual)
      )
    )
    assertEquals(
      wired.outgoing,
      Vector(
        Edge.Outgoing(Edge.Name.of(cove), Edge.Kind.References),
        Edge.Outgoing(Edge.Name("zq_article"), Edge.Kind.Cites),
        Edge.Outgoing(Edge.Name("Not A Key"), Edge.Kind.Cites)
      )
    )

  test("a parked edge moves to the source its target names, by the resolver, unless that is its own source"):
    val parked = Vector(
      Edge.Unresolved(from = tell, to = Edge.Name("ZqBeta2001"), kind = Edge.Kind.Refutes, creator = manual),
      Edge.Unresolved(from = cove, to = Edge.Name("zqbeta2001"), kind = Edge.Kind.Cites, creator = manual),
      Edge.Unresolved(from = tell, to = Edge.Name("zqnobody"), kind = Edge.Kind.Cites, creator = manual)
    )
    val moved = Edge.Unresolved.moved(parked, Map(Citekey("zqbeta2001") -> cove), robot, at)
    assertEquals(
      moved,
      Vector(
        Edge.Moved(
          parked = parked(0),
          resolved = Edge(from = tell, to = cove, kind = Edge.Kind.Refutes, creator = robot, created = Some(at))
        )
      )
    )
    assertEquals(Edge.Count.of(moved), Edge.Count(1))

package com.histmersion
package web.graph

import api.library.Citekey
import api.library.citations.{Edge, Graph}
import kernel.boundary.dom.DomValue
import web.kernel.map.ScreenPoint

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import scala.annotation.tailrec

final class CitationLayoutLawSuite extends FunSuite:
  private val settings = CitationLayout.Settings(
    Map(
      CitationLayout.Parameter.Repulsion -> CitationLayout.Value(3000.0),
      CitationLayout.Parameter.Spring -> CitationLayout.Value(0.008),
      CitationLayout.Parameter.RestLength -> CitationLayout.Value(120.0),
      CitationLayout.Parameter.Damping -> CitationLayout.Value(0.92),
      CitationLayout.Parameter.Centering -> CitationLayout.Value(0.01),
      CitationLayout.Parameter.MaxStep -> CitationLayout.Value(12.0)
    )
  )
  private val root = Citekey("root")
  private def graph(total: Int): Graph =
    val nodes = Vector.tabulate(total)(index =>
      Graph.Node(
        if index == 0 then root
        else summon[DomValue[Citekey]].read(s"node-$index").toOption.getOrElse(fail("bad fixture citekey")),
        None,
        None,
        None,
        Graph.Depth(1)
      )
    )
    Graph(
      root,
      Graph.Depth(2),
      nodes,
      nodes.drop(1).map(node => Graph.Link(source = root, target = node.id, Edge.Kind.References))
    )

  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  @tailrec private def advanced(layout: CitationLayout, remaining: Int): CitationLayout =
    if remaining <= 0 then layout else advanced(layout.step(settings, Set.empty), remaining - 1)

  test("layout preserves node identities, finite coordinates, and a fixed root through simulation"):
    holds(Prop.forAll(Gen.choose(0, 20), Gen.choose(0, 20)) { (total, ticks) =>
      val original = CitationLayout.start(graph(total), settings)
      val result = advanced(original, ticks)
      result.nodes.map(_.source.id) == original.nodes.map(_.source.id) && result.nodes.forall(node =>
        node.at.x.number.isFinite && node.at.y.number.isFinite && node.velocity.x.number.isFinite && node.velocity.y.number.isFinite
      ) && result.nodes.find(_.source.id == root).forall(_.at == ScreenPoint.at(x = 0, y = 0))
    })

  test("layout order and initial placement are deterministic under input permutation"):
    val original = graph(10)
    val reversed = Graph(original.root, original.depth, original.nodes.reverse, original.links)
    assertEquals(
      CitationLayout.start(original, settings).nodes.map(_.at),
      CitationLayout.start(reversed, settings).nodes.map(_.at)
    )

  test("dangling, repeated and self links are removed before simulation"):
    val original = graph(4)
    val dirty = Graph(
      root,
      original.depth,
      original.nodes ++ original.nodes,
      original.links ++ original.links ++ Vector(
        Graph.Link(source = root, target = Citekey("absent"), Edge.Kind.Cites),
        Graph.Link(source = root, target = root, Edge.Kind.Cites)
      )
    )
    val result = CitationLayout.start(dirty, settings)
    assertEquals(result.nodes.size, 4)
    assertEquals(result.links, original.links)

  test("dragging never moves the pinned root; pinned nodes stay where the user placed them"):
    val original = CitationLayout.start(graph(4), settings)
    val target = original.nodes.find(_.source.id != root).getOrElse(fail("no non-root node"))
    val at = ScreenPoint.at(x = 50, y = -40)
    val dragged = original.moved(target.source.id, at).moved(root, at).step(settings, Set(target.source.id))
    assertEquals(dragged.nodes.find(_.source.id == root).map(_.at), Some(ScreenPoint.at(x = 0, y = 0)))
    assertEquals(dragged.nodes.find(_.source.id == target.source.id).map(_.at), Some(at))

  test("each tick bounds displacement, so even coincident nodes remain finite"):
    val original = CitationLayout.start(graph(8), settings)
    val coincident = CitationLayout(
      root,
      original.nodes.map(node =>
        CitationLayout.Node(node.source, at = ScreenPoint.at(x = 0, y = 0), velocity = ScreenPoint.at(x = 0, y = 0))
      ),
      original.links
    )
    val result = coincident.step(settings, Set.empty)
    assert(result.nodes.forall(node => node.at.x.number.isFinite && node.at.y.number.isFinite))

  test("the legend includes only present statuses and edge kinds in a fixed order"):
    val original = graph(3)
    val (statuses, kinds) = GraphPanel.legend(original)
    assertEquals(statuses.map(_.toString), Vector("Unassessed"))
    assertEquals(kinds, Vector(Edge.Kind.References))

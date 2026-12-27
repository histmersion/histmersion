package com.histmersion
package api.samples.library

import api.kernel.time.Year
import api.library.Citekey
import api.library.citations.{Edge, Graph}
import api.library.findings.Finding
import api.library.search.{Search, Spot}
import api.library.sources.Source
import api.samples.WireSample

import hearth.kindlings.optics.syntax.*

object LibrarySamples:
  def spot: Spot =
    Spot(
      citekey = Citekey("fixture-source"),
      title = Source.Title("A dated source"),
      claim = Finding.Claim("Evidence already in the feature"),
      regionName = Some(Finding.Region("Fixture")),
      lon = Some(Finding.Degrees(20.0)),
      lat = Some(Finding.Degrees(40.0)),
      periodStart = Some(Year(-30L)),
      periodEnd = Some(Year(30L)),
      confidence = None,
      significance = None,
      doi = None,
      sourceKind = Some(Spot.Kind.Paper)
    )

  def spots: Spot.Page =
    Spot.Page(total = Search.Count(1), hits = Vector(spot), offset = Search.Count(0), next = None)

  def graph: Graph =
    Graph(
      root = Citekey("fixture-source"),
      depth = Graph.Depth(2),
      nodes = Vector(
        Graph.Node(
          id = Citekey("fixture-source"),
          title = Some(Source.Title("A dated source")),
          year = Some(Year(900L)),
          status = Some(Source.Status.Foundational),
          depth = Graph.Depth(0)
        ),
        Graph.Node(
          id = Citekey("fixture-target"),
          title = Some(Source.Title("A cited source")),
          year = Some(Year(890L)),
          status = Some(Source.Status.Current),
          depth = Graph.Depth(1)
        )
      ),
      links = Vector(
        Graph.Link(source = Citekey("fixture-source"), target = Citekey("fixture-target"), kind = Edge.Kind.References)
      )
    )

  def listed: Search.Listed =
    Search.Listed(
      citekey = Citekey("zz_a"),
      title = Source.Title("First source"),
      year = None,
      status = Source.Status.Current,
      topics = Vector.empty,
      regions = Vector.empty,
      periodStart = None,
      periodEnd = None,
      summary = None,
      snippet = None,
      matchedHeading = None,
      doi = None,
      authors = Vector.empty
    )

  def hitFor(citekey: Citekey, title: Source.Title): Search.Hit =
    Search.Hit(
      source = listed.modify(_.citekey).setTo(citekey).modify(_.title).setTo(title),
      matched = Vector.empty,
      why = Vector.empty
    )

  def found: Search.Found =
    Search.Found(
      total = Search.Count(3),
      hits = Vector(
        hitFor(Citekey("zz_a"), Source.Title("First source")),
        hitFor(Citekey("zz_b"), Source.Title("Second source")),
        hitFor(Citekey("zz_c"), Source.Title("Third source"))
      ),
      offset = Search.Count(0),
      next = None
    )

  def exported: Vector[WireSample] = Vector(
    WireSample.of(WireSample.File("library/findings-page"), spots),
    WireSample.of(WireSample.File("library/graph"), graph),
    WireSample.of(WireSample.File("library/sources"), found)
  )

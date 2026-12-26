package com.histmersion
package domain.library.workflows.enrich

import domain.kernel.geo.{Latitude, LatLon, Longitude}
import domain.kernel.time.{Period, Year}
import domain.library.Citekey
import domain.library.WritingControllers
import domain.library.citations.Edge
import domain.library.findings.Finding
import domain.library.sources.{Patch, Source}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class DocumentsSuite extends FunSuite:
  test("a patch projection parses back to the same status, dated finding and merge operations"):
    val period = Period.from(start = Year(-1600L), end = Year(-1200L)).getOrElse(fail("period"))
    val input = Finding.Input(
      Finding.Claim("The ship carried tin."),
      Some(Finding.Region("Synthetic Harbour")),
      Some(LatLon(Latitude(36.1), Longitude(31.4))),
      Some(period),
      None,
      Vector(Finding.Tag("tin")),
      Some(Finding.Confidence.High),
      None
    )
    val patch = Patch.empty
      .modify(_.metadata.status)
      .setTo(Some(Source.Status.Current))
      .modify(_.summary)
      .setTo(Some(Source.Summary("A checked summary.")))
      .modify(_.period)
      .setTo(Patch.Edit.Replaced(period))
      .modify(_.tags)
      .setTo(Some(Patch.Tags(add = Vector(Source.Tag("tin")), remove = Vector.empty, replace = None)))
      .modify(_.findings)
      .setTo(Some(Patch.Findings(Vector(input), Vector.empty, None)))
      .modify(_.edges)
      .setTo(
        Some(
          Patch.Edges(
            add = Vector(Edge.Input(Edge.Name.of(Citekey("zqreference2000_evidence")), Edge.Kind.References, None)),
            remove = Vector.empty
          )
        )
      )
    val restored =
      WritingControllers.domain(Documents.wire(patch)).fold(error => fail(error.toString), identity)
    assertEquals(restored.metadata.status, patch.metadata.status)
    assertEquals(restored.summary, patch.summary)
    assertEquals(restored.period, patch.period)
    assertEquals(restored.tags.map(_.add), patch.tags.map(_.add))
    assertEquals(restored.findings.toVector.flatMap(_.add).map(_.point), Vector(input.point))
    assertEquals(restored.findings.toVector.flatMap(_.add).map(_.period), Vector(input.period))
    assertEquals(restored.edges.map(_.add), patch.edges.map(_.add))

  test("an empty patch projects no change or replacement and clear operations remain explicit"):
    val wire = Documents.wire(Patch.empty)
    val unchanged = WritingControllers.domain(wire).fold(error => fail(error.toString), identity)
    assertEquals(unchanged.metadata, Patch.Metadata.unchanged)
    assertEquals(wire.findings, None)
    assertEquals(wire.tags, None)
    val cleared = Patch.empty.modify(_.metadata.clear).setTo(Set(Patch.Field.CalibreId, Patch.Field.Doi))
    val restored =
      WritingControllers.domain(Documents.wire(cleared)).fold(error => fail(error.toString), identity)
    assertEquals(restored.metadata.clear, cleared.metadata.clear)

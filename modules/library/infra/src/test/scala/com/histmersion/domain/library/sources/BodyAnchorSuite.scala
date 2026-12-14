package com.histmersion
package domain.library.sources

import domain.catalogue.events.Event
import domain.catalogue.evidence.Attestation

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class BodyAnchorSuite extends FunSuite:
  private def attestation(quote: Attestation.Quote): Attestation = Attestation(
    id = Attestation.Id(1L),
    citekey = Event.Citekey("anchor2000_test"),
    targetType = Attestation.TargetType.Event,
    targetId = Attestation.TargetId("event"),
    quote = Some(quote),
    page = Some(Attestation.PageLabel("12")),
    charStart = Some(Attestation.CharStart(999)),
    charEnd = Some(Attestation.CharEnd(1000)),
    chunkOrd = Some(Attestation.ChunkOrd(99))
  )

  test("exact quote surroundings outrank old offsets and retain the evidence identity"):
    val selected = attestation(Attestation.Quote("gate"))
      .modify(_.prefix)
      .setTo(Some(Attestation.Prefix("south ")))
      .modify(_.suffix)
      .setTo(Some(Attestation.Suffix(" faced")))
      .modify(_.charStart)
      .setTo(Some(Attestation.CharStart(6)))
    val body = Body.whole(Body.Text("north gate stood; south gate faced the sea"))
    val found = body.reanchored(selected).get
    assertEquals(found.charStart, Some(Attestation.CharStart(24)))
    assertEquals(found.charEnd, Some(Attestation.CharEnd(28)))
    assertEquals(found.chunkOrd, Some(Attestation.ChunkOrd(0)))
    assertEquals(
      found
        .modify(_.charStart)
        .setTo(selected.charStart)
        .modify(_.charEnd)
        .setTo(selected.charEnd)
        .modify(_.chunkOrd)
        .setTo(selected.chunkOrd),
      selected
    )

  test("whitespace fallback maps offsets into the original body and locates its actual chunk"):
    val body = Body(
      Vector(
        Body.Chunk(Body.Chunk.Ord(0), None, Body.Text("earlier")),
        Body.Chunk(Body.Chunk.Ord(1), None, Body.Text("the gate\n\t faced the sea"))
      )
    )
    val found = body.reanchored(attestation(Attestation.Quote("gate faced"))).get
    assertEquals(found.charStart, Some(Attestation.CharStart(13)))
    assertEquals(found.charEnd, Some(Attestation.CharEnd(25)))
    assertEquals(found.chunkOrd, Some(Attestation.ChunkOrd(1)))
    assertEquals(body.reanchored(attestation(Attestation.Quote("missing"))), None)
    assertEquals(body.reanchored(attestation(Attestation.Quote("  \t"))), None)

  test("equal context uses distance then document order; overlapping occurrences remain candidates"):
    val body = Body.whole(Body.Text("aaaa"))
    val selected = attestation(Attestation.Quote("aa")).modify(_.charStart).setTo(Some(Attestation.CharStart(1)))
    assertEquals(body.reanchored(selected).flatMap(_.charStart), Some(Attestation.CharStart(1)))
    val cut = Body(
      Vector(
        Body.Chunk(Body.Chunk.Ord(0), None, Body.Text("first")),
        Body.Chunk(Body.Chunk.Ord(1), None, Body.Text("last"))
      )
    )
    val crossing = cut.reanchored(attestation(Attestation.Quote("first\n\nlast"))).get
    assertEquals(crossing.charStart, Some(Attestation.CharStart(0)))
    assertEquals(crossing.chunkOrd, None)

  test("raw scan offsets retain headings that the search chunks omit"):
    val raw = Body.Text("# Heading\n\ngate faced the sea\n")
    val found = raw.reanchored(attestation(Attestation.Quote("gate faced")), Body.Length(100)).get
    assertEquals(found.charStart, Some(Attestation.CharStart(11)))
    assertEquals(found.charEnd, Some(Attestation.CharEnd(21)))
    assertEquals(found.chunkOrd, Some(Attestation.ChunkOrd(0)))

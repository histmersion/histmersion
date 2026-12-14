package com.histmersion
package domain.library.findings.exchange

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.geo.{Latitude, Longitude}
import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.findings.Finding as LibraryFinding
import util.data.exchange.{Bundle, Span}
import util.identity.{Origin, Record}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, ZoneOffset}
import java.util.UUID

final class FindingSuite extends FunSuite:
  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-14T00:00:00Z"), ZoneOffset.UTC)
  private def original: Finding = Finding(
    uid = Id.of[Record](UUID.fromString("00000000-0000-0000-0000-000000000001")),
    origin = Id.of[Origin](UUID.fromString("00000000-0000-0000-0000-000000000002")),
    sourceUid = Id.of[Record](UUID.fromString("00000000-0000-0000-0000-000000000003")),
    id = LibraryFinding.Id("zqalpha2000_walls#1"),
    claim = LibraryFinding.Claim("The city walls burned"),
    region = Some(LibraryFinding.Region("Łódź")),
    lon = Some(Longitude(19.45)),
    lat = Some(Latitude(51.76)),
    period = Some(Span.from(start = Some(Year(-300)), end = Some(Year(-100))).toOption.get),
    periodName = Some(LibraryFinding.PeriodName("Local span")),
    tags = Vector(LibraryFinding.Tag("Late Bronze")),
    confidence = Some(LibraryFinding.Confidence.High),
    significance = None,
    updatedAt = Bundle.Time.now(clock),
    creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Rest))
  )

  private def settings: Finding.Settings = Finding.Settings(Finding.Km(50.0), Finding.Similarity(0.6))

  test("folding keeps local identity and point, narrows the span and retains cautious confidence"):
    val local = original
    val incoming = local
      .modify(_.period)
      .setTo(Some(Span.from(start = Some(Year(-200)), end = Some(Year(-100))).toOption.get))
      .modify(_.periodName)
      .setTo(Some(LibraryFinding.PeriodName("Bundle span")))
      .modify(_.confidence)
      .setTo(Some(LibraryFinding.Confidence.Contested))
      .modify(_.significance)
      .setTo(Some(LibraryFinding.Significance.Analysis))
      .modify(_.tags)
      .setTo(Vector(LibraryFinding.Tag("late_bronze")))
      .modify(_.creator)
      .setTo(Creator.unrecorded)
    val merged = local.folded(incoming)
    assertEquals(merged.uid, local.uid)
    assertEquals(merged.creator, local.creator)
    assertEquals(merged.period, incoming.period)
    assertEquals(merged.periodName, incoming.periodName)
    assertEquals(merged.confidence, incoming.confidence)
    assertEquals(merged.tags, local.tags)
    assertEquals(merged.significance, incoming.significance)

  test("matching pairs the same claim before a near duplicate and never reuses a local row"):
    val local = original
    val same = local
      .modify(_.uid)
      .setTo(Id.of[Record](UUID.fromString("00000000-0000-0000-0000-000000000004")))
      .modify(_.claim)
      .setTo(LibraryFinding.Claim("Burned city walls"))
    val near = same
      .modify(_.uid)
      .setTo(Id.of[Record](UUID.fromString("00000000-0000-0000-0000-000000000005")))
      .modify(_.id)
      .setTo(LibraryFinding.Id("zqalpha2000_walls#2"))
      .modify(_.claim)
      .setTo(LibraryFinding.Claim("City walls burned completely"))
    val matches = Finding.matches(local = Vector(local), incoming = Vector(near, same), settings)
    assertEquals(
      matches.collect { case Finding.Match.Same(incoming, found) => (incoming.uid, found.uid) },
      Vector(same.uid -> local.uid)
    )
    assertEquals(matches.collect { case Finding.Match.Unmatched(incoming) => incoming.uid }, Vector(near.uid))
    assertEquals(Finding.matches(local = Vector(local), incoming = Vector(same, near), settings), matches)

  test("a source rename changes the displayed finding id while preserving its identities"):
    val local = original
    val renamed = local.renamed(from = Citekey("zqalpha2000_walls"), to = Citekey("zqbeta2000_walls"))
    assertEquals(renamed.id, LibraryFinding.Id("zqbeta2000_walls#1"))
    assertEquals(renamed.uid, local.uid)
    assertEquals(renamed.sourceUid, local.sourceUid)
    assertEquals(renamed.creator, local.creator)

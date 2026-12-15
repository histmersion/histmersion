package com.histmersion
package domain.library.findings

import domain.kernel.entity.Id
import domain.kernel.geo.{Latitude, LatLon, Longitude}
import domain.kernel.time.{Period, Year}
import domain.library.Citekey
import domain.library.sources.Samples
import util.data.exchange.Fingerprint
import util.identity.Record

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.Instant

final class FindingFoldSuite extends FunSuite:
  private def finding(key: Citekey, ordinal: Int, claim: Finding.Claim): Finding =
    val input = Finding.Input(
      claim,
      Some(Finding.Region("Anatolia")),
      Some(LatLon(Latitude(40.0), Longitude(34.6))),
      Period.from(start = Year(-1400L), end = Year(-1200L)).toOption,
      None,
      Vector.empty,
      Some(Finding.Confidence.High),
      None
    )
    Finding.Numbered
      .of(key, Vector.fill(ordinal + 1)(input))
      .last
      .fresh(
        key,
        Id.v7[Record](Instant.parse("2026-12-05T09:00:00Z"), Id.Random(high = ordinal.toLong, low = ordinal.toLong)),
        Finding.Made(Samples.tell.creator, Finding.Time.lift.carried(Samples.tell.updated), Samples.origin)
      )

  test("same and near findings pair one to one with deterministic label ties and time/place gates"):
    val home = Citekey("home2000_work")
    val work = Citekey("work2000_work")
    val left = Vector(
      finding(home, 1, Finding.Claim("Tarhunna is the storm god of Hatti")),
      finding(home, 2, Finding.Claim("The storm god Tarhunna ruled Hatti"))
    )
    val right = Vector(
      finding(work, 3, Finding.Claim("the storm god of Hatti is Tarhunna")),
      finding(work, 4, Finding.Claim("Tarhunna the storm god ruled Hatti and Arinna")),
      finding(work, 5, Finding.Claim("Hattusa burned around 1180 BC")),
      finding(work, 6, Finding.Claim("Tarhunna is the storm god of Hatti"))
        .modify(_.period)
        .setTo(Period.from(start = Year(-500L), end = Year(-400L)).toOption)
    )
    val matches = Finding.matches(left = left, right = right, Finding.Kilometres(50.0), Fingerprint.Similarity(0.6))
    assertEquals(matches.collect { case Finding.Match.Same(r, l) => r.id -> l.id }, Vector(right(0).id -> left(0).id))
    assertEquals(
      matches.collect { case Finding.Match.Near(r, l, _) => r.id -> l.id },
      Vector(right(1).id -> left(1).id)
    )
    assertEquals(matches.collect { case Finding.Match.Unmatched(r) => r.id }, Vector(right(2).id, right(3).id))
    assertEquals(
      Finding
        .matches(left = left.reverse, right = right.reverse, Finding.Kilometres(50.0), Fingerprint.Similarity(0.6)),
      matches
    )
    val far = right.head
      .modify(_.point)
      .setTo(Some(LatLon(Latitude(50.0), Longitude(10.0))))
      .modify(_.region)
      .setTo(Some(Finding.Region("Bavaria")))
    assertEquals(left.head.samePlace(far, Finding.Kilometres(50.0)), Finding.Threshold.Missed)
    assertEquals(
      left.head.samePlace(far.modify(_.region).setTo(Some(Finding.Region("anatolia"))), Finding.Kilometres(50.0)),
      Finding.Threshold.Met
    )

  test("empty claim word sets are near duplicates rather than an exact claim match"):
    val left = finding(Citekey("home2000_work"), 1, Finding.Claim(""))
    val right = finding(Citekey("work2000_work"), 2, Finding.Claim(""))
    val matches =
      Finding.matches(left = Vector(left), right = Vector(right), Finding.Kilometres(50.0), Fingerprint.Similarity(0.6))
    assertEquals(
      matches.collect { case Finding.Match.Near(r, l, score) => (r.uid, l.uid, score) },
      Vector((right.uid, left.uid, Finding.Similarity(1d)))
    )

  test("folds retain the local claim and provenance, choose cautious confidence and narrower dates"):
    val left = finding(Citekey("home2000_work"), 1, Finding.Claim("The walls"))
      .modify(_.tags)
      .setTo(Vector(Finding.Tag("Storm-God")))
    val right = finding(Citekey("work2000_work"), 2, Finding.Claim("Walls"))
      .modify(_.tags)
      .setTo(Vector(Finding.Tag("storm_god"), Finding.Tag("work")))
      .modify(_.confidence)
      .setTo(Some(Finding.Confidence.Low))
      .modify(_.period)
      .setTo(Period.from(start = Year(-1300L), end = Year(-1250L)).toOption)
      .modify(_.periodName)
      .setTo(Some(Finding.PeriodName("narrow")))
    val folded = left.folded(right)
    assertEquals(folded.uid, left.uid)
    assertEquals(folded.id, left.id)
    assertEquals(folded.claim, left.claim)
    assertEquals(folded.creator, left.creator)
    assertEquals(folded.origin, left.origin)
    assertEquals(folded.updated, left.updated)
    assertEquals(folded.confidence, right.confidence)
    assertEquals(folded.period, right.period)
    assertEquals(folded.periodName, right.periodName)
    assertEquals(folded.tags, Vector(Finding.Tag("Storm-God"), Finding.Tag("work")))
    val key = Citekey("home2000_work")
    assertEquals(
      Finding.Id.following(
        key,
        Set(Finding.Id("home2000_work#1"), Finding.Id("home2000_work#7"), Finding.Id("other2000_work#9")),
        Finding.Count(2)
      ),
      Vector(Finding.Id("home2000_work#8"), Finding.Id("home2000_work#9"))
    )
    assertEquals(Finding.Id.following(key, Set.empty, Finding.Count(1)), Vector(Finding.Id("home2000_work#1")))

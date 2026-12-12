package com.histmersion
package domain.catalogue.evidence

import domain.catalogue.events.Event

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class EventMatcherSuite extends FunSuite:
  private def weights: EventMatcher.Weights = EventMatcher.Weights(
    km = EventMatcher.Weights.Km.lifted(150.0),
    years = EventMatcher.Weights.Years.lifted(100L),
    name = EventMatcher.Weights.Name.lifted(1.0),
    finding = EventMatcher.Weights.Finding.lifted(0.6),
    minScore = EventMatcher.Weights.MinScore.lifted(0.3),
    minNameChars = EventMatcher.Weights.MinNameChars.lifted(5),
    maxCandidates = EventMatcher.Weights.MaxCandidates.lifted(12),
    sourcesPerName = EventMatcher.Weights.SourcesPerName.lifted(50),
    nearFindingsLimit = EventMatcher.Weights.NearFindingsLimit.lifted(500)
  )

  private def near(id: String, citekey: String, km: Double, yearGap: Long): EventMatcher.NearFinding =
    EventMatcher.NearFinding(
      id = Event.FindingRef.Id.lifted(id),
      citekey = Event.Citekey.lifted(citekey),
      km = Event.FindingRef.Km.lifted(km),
      yearGap = Event.FindingRef.YearGap.lifted(yearGap)
    )

  private def passage(name: String, quote: String, start: Long): Event.Candidate.Passage =
    Event.Candidate.Passage(
      name = Event.Candidate.Passage.Name.lifted(name),
      quote = Event.Candidate.Passage.Quote.lifted(quote),
      start = Event.Candidate.Passage.Start.lifted(start),
      end = Event.Candidate.Passage.End.lifted(start + 8L),
      context = Event.Candidate.Passage.Context.lifted("context")
    )

  test(
    "searchNames trims, collapses whitespace, drops short and generic words, dedupes case-insensitively, longest first"
  ):
    val found = EventMatcher.searchNames(
      Vector("  Zzhill   Siege ", "battle", "War", "zz", "ZZHILL SIEGE", "Ashfall of Zzport"),
      EventMatcher.Weights.MinNameChars.lifted(5)
    )
    assertEquals(found, Vector("Ashfall of Zzport", "Zzhill Siege"))

  test("findingWeight falls linearly in space and time and is zero beyond the tolerance"):
    val w = weights
    assertEquals(
      EventMatcher.FindingWeight.rawOf(
        EventMatcher.findingWeight(near(id = "f1", citekey = "ck", km = 75.0, yearGap = 50L), w)
      ),
      0.25,
      1e-9
    )
    assertEquals(
      EventMatcher.FindingWeight.rawOf(
        EventMatcher.findingWeight(near(id = "f2", citekey = "ck", km = 200.0, yearGap = 0L), w)
      ),
      0.0,
      1e-9
    )
    assertEquals(
      EventMatcher.FindingWeight.rawOf(
        EventMatcher.findingWeight(near(id = "f3", citekey = "ck", km = 0.0, yearGap = 100L), w)
      ),
      0.0,
      1e-9
    )
    assertEquals(
      EventMatcher.FindingWeight.rawOf(
        EventMatcher.findingWeight(near(id = "f4", citekey = "ck", km = 0.0, yearGap = 0L), w)
      ),
      1.0,
      1e-9
    )

  test("candidates score near findings and naming passages, filter by minScore, order by score then citekey and cap"):
    val w = weights
    val named = Map(
      Event.Citekey.lifted("zzb_named") -> Vector(passage(name = "Battle of Zzhill", quote = "the battle", start = 3L)),
      Event.Citekey.lifted("zza_near") -> Vector.empty
    )
    val found = EventMatcher.candidates(
      Event.Id.lifted("e1"),
      Vector(
        near(id = "f1", citekey = "zza_near", km = 0.0, yearGap = 0L),
        near(id = "f2", citekey = "zzc_far", km = 500.0, yearGap = 400L)
      ),
      named,
      w
    )
    assertEquals(found.map(c => Event.Citekey.rawOf(c.citekey)), Vector("zzb_named", "zza_near"))
    val namedOne = found.head
    assertEquals(Event.Candidate.Score.rawOf(namedOne.score), 1.0, 1e-9)
    assert(
      namedOne.reasons.map(Event.Candidate.Reason.rawOf).exists(_.contains("names it 1 time: \"the battle\"")),
      namedOne.reasons.toString
    )
    val nearOne = found(1)
    assertEquals(Event.Candidate.Score.rawOf(nearOne.score), 0.6, 1e-9)
    assertEquals(nearOne.findings.map(Event.Candidate.Finding.rawOf), Vector("f1"))
    assert(
      nearOne.reasons.map(Event.Candidate.Reason.rawOf).exists(_.contains("1 finding within 0 km")),
      nearOne.reasons.toString
    )
    val capped = EventMatcher.candidates(
      Event.Id.lifted("e1"),
      Vector.empty,
      named,
      w.modify(_.maxCandidates).setTo(EventMatcher.Weights.MaxCandidates.lifted(1))
    )
    assertEquals(capped.map(c => Event.Citekey.rawOf(c.citekey)), Vector("zzb_named"))
    val below = EventMatcher.candidates(
      Event.Id.lifted("e1"),
      Vector(near(id = "f2", citekey = "zzc_far", km = 500.0, yearGap = 400L)),
      Map.empty,
      w
    )
    assertEquals(below, Vector.empty)

  test("attestationPassage picks the longest passage name, earliest start on a tie"):
    val ps = Vector(
      passage(name = "Battle", quote = "a", start = 10L),
      passage(name = "Battle of Zzhill", quote = "b", start = 30L),
      passage(name = "Battle of Zzhill", quote = "c", start = 5L)
    )
    assertEquals(
      EventMatcher.attestationPassage(ps).map(p => Event.Candidate.Passage.Quote.rawOf(p.quote)),
      Some("c")
    )
    assertEquals(EventMatcher.attestationPassage(Vector.empty), None)

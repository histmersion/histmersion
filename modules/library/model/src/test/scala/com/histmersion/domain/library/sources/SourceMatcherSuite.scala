package com.histmersion
package domain.library.sources

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.time.Year
import domain.library.Citekey
import util.data.exchange.{
  Bundle,
  BundlePlan,
  Fingerprint,
  Kind,
  MatchWeights,
  MergeSettings,
  MinHash,
  PlanQuestions,
  PlanRelabels
}
import util.identity.{Origin, Record}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import java.time.{Clock, Instant, ZoneOffset}
import java.util.UUID

final class SourceMatcherSuite extends FunSuite:
  private def clock: Clock = Clock.fixed(Instant.parse("2026-10-01T09:00:00Z"), ZoneOffset.UTC)
  private def source(index: Int, key: Citekey): Source = Source(
    citekey = key,
    uid = Id.of[Record](new UUID(0L, index.toLong)),
    title = Source.Title("The Ancient Near East"),
    authors = Vector(Source.Author("Amélie Kuhrt")),
    doi = None,
    year = Some(Year(1995L)),
    venue = None,
    status = Source.Status.Unassessed,
    topics = Vector.empty,
    regions = Vector.empty,
    tags = Vector.empty,
    period = None,
    citedBy = None,
    influential = None,
    summary = None,
    notes = None,
    provenance = None,
    calibre = None,
    sha256 = None,
    licence = None,
    added = Source.Added.of(clock),
    updated = Source.Time.of(clock),
    creator = Creator.unrecorded,
    origin = Id.of[Origin](new UUID(0L, 99L))
  )
  private def candidate(value: Source): Source.Matcher.Candidate = Source.Matcher.Candidate(
    value,
    BundlePlan.Line(
      Kind.Source,
      foreign = value.uid,
      uid = value.uid,
      label = PlanRelabels.Label.lift.carried(value.citekey),
      foreignRev = BundlePlan.Rev("foreign"),
      rev = BundlePlan.Rev("local"),
      BundlePlan.Presence.Live,
      Some(value.uid),
      Vector.empty,
      Bundle.Payload("{}")
    ),
    Set.empty,
    Vector.empty,
    None
  )
  private def weights: MatchWeights = MatchWeights(
    titleFingerprint = MatchWeights.Weight(9d),
    titleMain = MatchWeights.Weight(7d),
    titleSimilar = MatchWeights.Weight(5d),
    titleSimilarAtLeast = Fingerprint.Similarity(0.92d),
    titleTokens = MatchWeights.Weight(2d),
    titleTokensAtLeast = Fingerprint.Similarity(0.7d),
    titleDiffers = MatchWeights.Weight(-6d),
    authorsSame = MatchWeights.Weight(6d),
    authorsFirst = MatchWeights.Weight(4d),
    authorsOverlap = MatchWeights.Weight(2d),
    authorsDisjoint = MatchWeights.Weight(-5d),
    yearEqual = MatchWeights.Weight(3d),
    yearNear = MatchWeights.Weight(1.5d),
    yearReprint = MatchWeights.Weight(0.5d),
    yearFar = MatchWeights.Weight(-2d),
    venueEqual = MatchWeights.Weight(1d),
    venueDiffers = MatchWeights.Weight(-0.5d),
    bodySame = MatchWeights.Weight(8d),
    bodySameAtLeast = Fingerprint.Similarity(0.8d),
    bodyEdition = MatchWeights.Weight(2d),
    bodyEditionAtLeast = Fingerprint.Similarity(0.3d),
    bodyDiffers = MatchWeights.Weight(-4d),
    bodyDiffersBelow = Fingerprint.Similarity(0.1d),
    alias = MatchWeights.Weight(8d)
  )
  private def settings: MergeSettings = MergeSettings(
    autoMerge = MatchWeights.Weight(14d),
    newAtMost = MatchWeights.Weight(4d),
    MinHash.Size(64),
    Fingerprint.Similarity(0.6d),
    findingWithinKm = MergeSettings.Km(50d),
    weights,
    placeWithinKm = MergeSettings.Km(5d),
    Fingerprint.Similarity(0.8d),
    minhashSeed = MinHash.Seed(0x9e3779b9)
  )
  private def matcher: Source.Matcher = Source.Matcher(settings, Map.empty)

  test("equal normalized DOIs are strong evidence and a DOI on one side only is neutral"):
    val right = source(1, Citekey("zzwork1995_book")).modify(_.doi).setTo(Some(Source.Doi("https://doi.org/10.1/WORK")))
    val left = source(2, Citekey("zzhome1995_book")).modify(_.doi).setTo(Some(Source.Doi("10.1/work")))
    val compared = matcher.evidence(right = candidate(right), left = candidate(left))
    assertEquals(compared.strong, Vector(Source.Key.Doi))
    assertEquals(compared.score, MatchWeights.Weight(18d))
    val missing = matcher.evidence(right = candidate(right), left = candidate(left.modify(_.doi).setTo(None)))
    assertEquals(missing.strong, Vector.empty)
    assertEquals(missing.concerns, Set.empty)
    assertEquals(missing.score, compared.score)

  test("a shared original overrides two different DOIs and edition separation"):
    val hash = Source.Sha256("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")
    val right = source(1, Citekey("zzwork2024_book"))
      .modify(_.sha256)
      .setTo(Some(hash))
      .modify(_.doi)
      .setTo(Some(Source.Doi("10.1/right")))
      .modify(_.year)
      .setTo(Some(Year(2024L)))
    val left = source(2, Citekey("zzhome1995_book"))
      .modify(_.sha256)
      .setTo(Some(hash))
      .modify(_.doi)
      .setTo(Some(Source.Doi("10.1/left")))
    val matching = matcher.assigned(
      right = Vector(candidate(right)),
      left = Vector(candidate(left)),
      Some(PlanQuestions.Editions.Separate)
    )
    assertEquals(matching.pairs.map(_.tier), Vector(Source.Matcher.Tier.Strong))
    assertEquals(matching.pairs.flatMap(_.compared.strong), Vector(Source.Key.Original))
    assert(matching.pairs.forall(_.flags.isEmpty))

  test("edition merging removes the year flag while the score still decides automatic matching"):
    val right = candidate(source(1, Citekey("zzwork2024_book")).modify(_.year).setTo(Some(Year(2024L))))
    val left = candidate(source(2, Citekey("zzhome1995_book")))
    assertEquals(
      matcher.assigned(right = Vector(right), left = Vector(left), None).pairs.map(_.tier),
      Vector(Source.Matcher.Tier.Question)
    )
    val merged = matcher.assigned(right = Vector(right), left = Vector(left), Some(PlanQuestions.Editions.Merge))
    assertEquals(merged.pairs.map(_.tier), Vector(Source.Matcher.Tier.Question))
    assert(merged.pairs.forall(_.flags.isEmpty))
    assertEquals(merged.pairs.map(_.compared.score), Vector(MatchWeights.Weight(13d)))
    val lowerThreshold = Source.Matcher(settings.modify(_.autoMerge).setTo(MatchWeights.Weight(13d)), Map.empty)
    assertEquals(
      lowerThreshold
        .assigned(right = Vector(right), left = Vector(left), Some(PlanQuestions.Editions.Merge))
        .pairs
        .map(_.tier),
      Vector(Source.Matcher.Tier.Automatic)
    )
    assertEquals(
      matcher
        .assigned(right = Vector(right), left = Vector(left), Some(PlanQuestions.Editions.Separate))
        .unmatched
        .map(_.value.uid),
      Vector(right.value.uid)
    )

  test("aliases add their declared evidence and valid ISBN-10 and ISBN-13 identify one work"):
    val right = candidate(source(1, Citekey("zzwork1995_book")))
      .modify(_.isbns)
      .setTo(Vector(Source.Isbn("0-306-40615-2")))
    val left = candidate(source(2, Citekey("zzhome1995_book")))
      .modify(_.isbns)
      .setTo(Vector(Source.Isbn("9780306406157")))
      .modify(_.aliases)
      .setTo(Set(right.value.citekey))
    val compared = matcher.evidence(right = right, left = left)
    assertEquals(compared.strong, Vector(Source.Key.Isbn))
    assertEquals(compared.score, MatchWeights.Weight(26d))

  test("generated input permutations keep greedy one-to-one assignment and final UID ties"):
    val rights = Vector(candidate(source(2, Citekey("zzb1995_book"))), candidate(source(1, Citekey("zza1995_book"))))
    val lefts = Vector(candidate(source(4, Citekey("zzd1995_book"))), candidate(source(3, Citekey("zzc1995_book"))))
    def pairs(
        right: Vector[Source.Matcher.Candidate],
        left: Vector[Source.Matcher.Candidate]
    ): Vector[(Id[Record], Id[Record])] =
      matcher.assigned(right = right, left = left, None).pairs.map(pair => pair.right.value.uid -> pair.left.value.uid)
    val expected = Vector(rights(1).value.uid -> lefts(1).value.uid, rights(0).value.uid -> lefts(0).value.uid)
    val law = Prop.forAll(Gen.pick(2, rights).map(_.toVector), Gen.pick(2, lefts).map(_.toVector)) { (right, left) =>
      pairs(right = right, left = left) == expected
    }
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(100), law)
    assert(result.passed, result.toString)

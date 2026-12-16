package com.histmersion
package config.data

import util.data.exchange.{Fingerprint, MatchWeights, MergeSettings, MinHash}

import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class MergeConfigSuite extends FunSuite:
  private def config = ConfigFactory.parseString("""histmersion.merge {
    auto-merge = 14
    new-at-most = 4
    minhash-size = 64
    minhash-seed = -1640531527
    finding-near-at-least = 0.6
    finding-within-km = 50
    place-within-km = 5
    place-overlap-at-least = 0.8
    apply-wait-seconds = 20
    weights {
      title-fingerprint = 9
      title-main = 7
      title-similar = 5
      title-similar-at-least = 0.92
      title-tokens = 2
      title-tokens-at-least = 0.7
      title-differs = -6
      authors-same = 6
      authors-first = 4
      authors-overlap = 2
      authors-disjoint = -5
      year-equal = 3
      year-near = 1.5
      year-reprint = 0.5
      year-far = -2
      venue-equal = 1
      venue-differs = -0.5
      body-same = 8
      body-same-at-least = 0.8
      body-edition = 2
      body-edition-at-least = 0.3
      body-differs = -4
      body-differs-below = 0.1
      alias = 8
    }
  }""")

  test("the merge block becomes explicit planner settings through derived mappings"):
    val settings = MergeConfig.read(config).fold(error => fail(error.toString), identity)
    assertEquals(settings.autoMerge, MatchWeights.Weight(14d))
    assertEquals(settings.newAtMost, MatchWeights.Weight(4d))
    assertEquals(settings.minhashSize, MinHash.Size(64))
    assertEquals(settings.minhashSeed, MinHash.Seed(0x9e3779b9))
    assertEquals(settings.findingNearAtLeast, Fingerprint.Similarity(0.6d))
    assertEquals(settings.findingWithinKm, MergeSettings.Km(50d))
    assertEquals(settings.placeWithinKm, MergeSettings.Km(5d))
    assertEquals(settings.placeOverlapAtLeast, Fingerprint.Similarity(0.8d))
    assertEquals(
      MatchWeights.Weight.total(
        Vector(settings.weights.titleFingerprint, settings.weights.authorsSame, settings.weights.yearEqual)
      ),
      MatchWeights.Weight(18d)
    )
    assertEquals(settings.weights.bodyDiffers, MatchWeights.Weight(-4d))
    assertEquals(settings.weights.titleSimilarAtLeast, Fingerprint.Similarity(0.92d))

  test("configuration overrides change weights and an empty MinHash is valid"):
    val overridden = ConfigFactory
      .parseString("""histmersion.merge {
      minhash-size = 0
      minhash-seed = 17
      weights.title-fingerprint = 2.5
    }""")
      .withFallback(config)
    val settings = MergeConfig.read(overridden).fold(error => fail(error.toString), identity)
    assertEquals(settings.minhashSize, MinHash.Size(0))
    assertEquals(settings.minhashSeed, MinHash.Seed(17))
    assertEquals(settings.weights.titleFingerprint, MatchWeights.Weight(2.5d))
    val invalid = ConfigFactory.parseString("histmersion.merge.minhash-size = -1").withFallback(config)
    assert(MergeConfig.read(invalid).isLeft)

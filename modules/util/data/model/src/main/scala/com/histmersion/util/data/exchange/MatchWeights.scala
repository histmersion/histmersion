package com.histmersion
package util.data.exchange

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

import scala.math.rint

final case class MatchWeights(
    titleFingerprint: MatchWeights.Weight,
    titleMain: MatchWeights.Weight,
    titleSimilar: MatchWeights.Weight,
    titleSimilarAtLeast: Fingerprint.Similarity,
    titleTokens: MatchWeights.Weight,
    titleTokensAtLeast: Fingerprint.Similarity,
    titleDiffers: MatchWeights.Weight,
    authorsSame: MatchWeights.Weight,
    authorsFirst: MatchWeights.Weight,
    authorsOverlap: MatchWeights.Weight,
    authorsDisjoint: MatchWeights.Weight,
    yearEqual: MatchWeights.Weight,
    yearNear: MatchWeights.Weight,
    yearReprint: MatchWeights.Weight,
    yearFar: MatchWeights.Weight,
    venueEqual: MatchWeights.Weight,
    venueDiffers: MatchWeights.Weight,
    bodySame: MatchWeights.Weight,
    bodySameAtLeast: Fingerprint.Similarity,
    bodyEdition: MatchWeights.Weight,
    bodyEditionAtLeast: Fingerprint.Similarity,
    bodyDiffers: MatchWeights.Weight,
    bodyDiffersBelow: Fingerprint.Similarity,
    alias: MatchWeights.Weight
) derives CanEqual

object MatchWeights:
  type Weight = Weight.T
  object Weight extends Newtype[Double, Pure]:
    def signed(value: Weight): PlanQuestions.Text =
      val weight = unwrap(value)
      val digits = if weight == rint(weight) then weight.toLong.toString
      else "%.1f".formatLocal(Locale.ROOT, weight)
      PlanQuestions.Text.read(if weight >= 0d then "+" + digits else digits)

    def total(parts: Vector[Weight]): Weight = carry(parts.map(unwrap).sum)

    def descending: Ordering[Weight] = summon[Ordering[Weight]].reverse

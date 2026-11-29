package com.histmersion
package web

import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

object PlaybackAreas:
  type AreaKey = AreaKey.T
  object AreaKey extends Newtype[String, Pure]
  type FadeYears = FadeYears.T
  object FadeYears extends Newtype[Double, Pure]
  type FractionalYear = FractionalYear.T
  object FractionalYear extends Newtype[Double, Pure]
  type Opacity = Opacity.T
  object Opacity extends Newtype[Double, Pure]
  type StepCount = StepCount.T
  object StepCount extends Newtype[Int, Pure]

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def alpha(ph: FractionalYear, start: FractionalYear, end: FractionalYear, fade: FadeYears): Opacity =
    if ph >= start && ph <= end then Opacity(1.0)
    else if fade.value <= 0 then Opacity(0.0)
    else
      val d = if ph < start then start.value - ph.value else ph.value - end.value
      Opacity(math.max(0.0, 1.0 - d / fade.value))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def step(a: Opacity, steps: StepCount = StepCount(20)): Opacity = Opacity(
    math.round(a.value * steps.value).toDouble / steps.value
  )

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def key(id: AreaKey, start: Option[FractionalYear], end: Option[FractionalYear]): AreaKey =
    AreaKey(s"${id.value}@${start.fold("")(_.value.toLong.toString)}..${end.fold("")(_.value.toLong.toString)}")

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def live(ph: FractionalYear, end: FractionalYear, fade: FadeYears): Boolean = end.value + fade.value >= ph.value

package com.histmersion
package web

import com.histmersion.web.map.*
import org.scalajs.dom

import scala.scalajs.js
import com.histmersion.api.catalogue.{EventGeo, EventPrecision, EventTier}
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.api.catalogue.EventSummary
import com.histmersion.api.Api
import com.histmersion.api.catalogue.Year
import com.histmersion.api.Html
import com.histmersion.lint.{tolerated, LintRule}

object EventMarker:
  type Color = Color.T
  object Color extends Newtype[String, Pure]
  type Description = Description.T
  object Description extends Newtype[String, Pure]
  type Ramp = Ramp.T
  object Ramp extends Newtype[Double, Pure]
  type TierClass = TierClass.T
  object TierClass extends Newtype[String, Pure]

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G44PlainDef, "pending G1 (the parameter takes the newtype, not its raw value)")
  def html(e: EventGeo, color: Color): Html = PointMarker.html(PointKinds.Events, e, color.value)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def describe(e: EventGeo): Description =
    Description(
      List(
        Some(e.label.value),
        Some(EventPlayback.note(e).value),
        e.dating.map(_.value),
        EventPrecision.label(e.precision),
        e.size.map(_.value),
        e.placeLabel.map(_.value),
        Some(if e.tier.value == EventTier.Catalogue then "catalogue only" else "attested")
      ).flatten.mkString(" · ")
    )

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def tierClass(tier: Api.EventQuery.Tier): TierClass =
    if tier.value == EventTier.Catalogue then TierClass("catalogue") else TierClass("attested")

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def rampAt(e: EventGeo, span: (Year, Year)): Ramp =
    val (lo, hi) = (span._1.value.min(span._2.value).toDouble, span._1.value.max(span._2.value).toDouble)
    Ramp(e.timeSpan.outer.fold(0.5) { (a, b) =>
      if hi == lo then 0.5 else (((a.value + b.value) / 2.0 - lo) / (hi - lo)).max(0).min(1)
    })

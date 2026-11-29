package com.histmersion
package web.map

import org.scalajs.dom

import scala.scalajs.js
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}
import com.histmersion.web.EventPlayback

@tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
final case class ShapeFeature(
    id: ShapeFeature.Id,
    geometry: js.Any,
    colour: ShapeFeature.Colour = ShapeFeature.Colour(""),
    dashed: ShapeFeature.Dashed = ShapeFeature.Dashed.Solid,
    alpha: ShapeFeature.Alpha = ShapeFeature.Alpha(1.0)
)

object ShapeFeature:
  type Id = Id.T
  object Id extends Newtype[String, Pure]
  type Colour = Colour.T
  object Colour extends Newtype[String, Pure]
  enum Dashed derives CanEqual:
    case Dashed, Solid
  object Dashed:
    extension (dashed: Dashed) def dashed: Boolean = dashed == Dashed
  export EventPlayback.Alpha

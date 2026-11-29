package com.histmersion
package web.map

import org.scalajs.dom

import scala.scalajs.js
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
final case class ShapeHit(set: ShapeHit.Set, id: ShapeHit.Id) derives CanEqual

object ShapeHit:
  type Set = Set.T
  object Set extends Newtype[String, Pure]
  export ShapeFeature.Id

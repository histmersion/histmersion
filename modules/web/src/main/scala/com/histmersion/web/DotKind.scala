package com.histmersion
package web

import org.scalajs.dom

import scala.scalajs.js
import com.histmersion.api.library.Finding
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.G9Prefix, "pending G9 (namespaces, not prefixes)")
enum DotKind(val one: DotKind.One, val many: DotKind.Many) derives CanEqual:
  case Finding extends DotKind(DotKind.One("finding"), DotKind.Many("findings"))
  case Site extends DotKind(DotKind.One("site"), DotKind.Many("sites"))
  case Event extends DotKind(DotKind.One("event"), DotKind.Many("events"))
  case Media extends DotKind(DotKind.One("picture"), DotKind.Many("pictures"))

object DotKind:
  type One = One.T
  object One extends Newtype[String, Pure]
  type Many = Many.T
  object Many extends Newtype[String, Pure]

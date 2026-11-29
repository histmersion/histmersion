package com.histmersion
package web

import com.histmersion.api.Wording
import com.raquo.laminar.api.L.*

import scala.scalajs.js
import com.histmersion.api.library.Source
import com.histmersion.lint.{tolerated, LintRule}

object StatusBadge:
  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def apply(s: Source.Status): HtmlElement =
    span(cls := s"status-badge st-${s.wire}", title := s"Status: ${Wording.status(s)} (${s.wire})", Wording.status(s))

package com.histmersion
package util.database

import com.histmersion.lint.{tolerated, LintRule}

object Unused:

  enum Why derives CanEqual:
    case Idempotent

    case Held

    case Reported

    case ReadBack

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def apply[A](answer: A, why: Why): Unit = ()

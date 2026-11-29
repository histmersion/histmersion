package com.histmersion
package util.ocr

import io.github.iltotore.iron.*
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Concept, "pending G5 (one concept, one type within a layer)")
type Seconds = Seconds.T
@tolerated(LintRule.Concept, "pending G5 (one concept, one type within a layer)")
object Seconds extends Newtype[Int, Pure]

package com.histmersion
package util.text

import java.text.Normalizer
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

object ComparedText:

  type Normalised = Normalised.T
  object Normalised extends Newtype[String, Pure]
  type NormaliseS = NormaliseS.T
  object NormaliseS extends Newtype[String, Pure]

  private val ligatures = List(
    "ﬀ" -> "ff",
    "ﬁ" -> "fi",
    "ﬂ" -> "fl",
    "ﬃ" -> "ffi",
    "ﬄ" -> "ffl",
    "ﬅ" -> "st",
    "ﬆ" -> "st",
    "æ" -> "ae",
    "œ" -> "oe"
  )

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def normalise(s: NormaliseS): Normalised =
    var t = Normalizer.normalize(s.value, Normalizer.Form.NFKC).toLowerCase(java.util.Locale.ROOT)
    ligatures.foreach((a, b) => t = t.replace(a, b))
    t = t
      .replace("­", "")
      .replaceAll("[‘’‚‛′`]", "'")
      .replaceAll("[“”„‟″«»]", "\"")
      .replaceAll("[‐‑‒–—―−]", "-")
      .replaceAll("(\\w)-[ \\t]*\\r?\\n[ \\t]*(\\w)", "$1$2")
      .replaceAll("[*_#>|]", " ")
      .replaceAll("\\s+", " ")
      .trim
    Normalised(t)

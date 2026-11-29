package com.histmersion
package domain.catalogue.evidence.passages

import com.histmersion.api.catalogue.MatchSpan
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.Title
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Direction, "pending G12 (a domain names only lower places)")
@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
final case class Passage(offset: Passage.Offset, text: Passage.Text, matches: List[MatchSpan])

object Passage:

  type Offset = Offset.T
  object Offset extends Newtype[Int, Pure]
  type Text = Text.T
  object Text extends Newtype[String, Pure]

  trait Source:
    def canonical(citekey: Citekey): Option[Citekey]

    def naming(name: Title, limit: PageSize): List[Citekey]

    def reader(citekey: Citekey): PassageReader

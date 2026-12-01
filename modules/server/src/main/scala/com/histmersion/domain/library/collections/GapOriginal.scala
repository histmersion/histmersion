package com.histmersion
package domain.library.collections

import com.histmersion.api.library.CalibreGap
import com.histmersion.api.library.CollectionGapRow
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.api.library.AuthorName
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
private[collections] enum GapOriginal(val label: GapOriginal.Label) derives CanEqual:
  case Local extends GapOriginal(GapOriginal.Label("local"))

  case Stored extends GapOriginal(GapOriginal.Label("stored"))

  case Unknown extends GapOriginal(GapOriginal.Label("unknown"))

  case Missing extends GapOriginal(GapOriginal.Label("none"))

private[collections] object GapOriginal:
  type Label = Label.T
  object Label extends Newtype[String, Pure]

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def row(g: CalibreGap): CollectionGapRow =
    val original = g.storedOriginal match
      case Some(stored) if stored.storedOriginal => Stored
      case Some(_)                               => Missing
      case None                                  => Unknown
    val inCalibre = g.calibreId.exists(_.value.trim.nonEmpty) ||
      g.provenance.exists(_.value.trim.toLowerCase(java.util.Locale.ROOT) == "calibre")
    CollectionGapRow(
      g.citekey,
      g.title,
      g.authors.map(a => AuthorName(a.value)),
      g.doi,
      g.year,
      g.venue,
      g.summary.map(x => x),
      g.topics.map(t => t),
      g.provenance.map(p => p),
      g.calibreId,
      g.isbn.map(i => i),
      g.storedOriginal.map(s =>
        (if s.storedOriginal then CollectionGapRow.StoredOriginal.Stored else CollectionGapRow.StoredOriginal.Missing)
      ),
      CollectionGapRow.Original(original.label.value),
      counted = (if original != Missing && !inCalibre then CollectionGapRow.Counted.Counted
                 else CollectionGapRow.Counted.Uncounted)
    )

package com.histmersion
package domain.library.sources

import com.histmersion.domain.library.sources.SourceColumns.given

import com.histmersion.util.database.given

import com.augustnagro.magnum.*
import com.histmersion.domain.library.Source
import com.histmersion.util.database.NewtypeColumns.given
import com.histmersion.domain.library.Citekey
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

final private[sources] case class FullSourceRow(
    citekey: Citekey,
    title: FullSourceRow.Title,
    authors: List[FullSourceRow.Authors],
    doi: Option[FullSourceRow.Doi],
    year: Option[Year],
    venue: Option[FullSourceRow.Venue],
    status: Source.Status,
    topics: List[FullSourceRow.Topics],
    regions: List[FullSourceRow.Regions],
    tags: List[FullSourceRow.Tags],
    periodStart: Option[Year],
    periodEnd: Option[Year],
    summary: Option[FullSourceRow.Summary],
    citedByCount: Option[FullSourceRow.CitedByCount],
    influentialCitations: Option[FullSourceRow.InfluentialCitations],
    provenance: Option[FullSourceRow.Provenance],
    calibreId: Option[FullSourceRow.CalibreId],
    ocrMarkdown: Option[FullSourceRow.OcrMarkdown],
    notes: Option[FullSourceRow.Notes],
    updatedAt: FullSourceRow.UpdatedAt
) derives DbCodec

@tolerated(LintRule.Visibility, "pending G11 (what only its (sub)domain names is package-private)")
object FullSourceRow:
  type Doi = Doi.T
  object Doi extends Newtype[String, Pure]
  @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
  type Title = domain.Title
  val Title: domain.Title.type = domain.Title
  type Authors = Authors.T
  object Authors extends Newtype[String, Pure]
  type Venue = Venue.T
  object Venue extends Newtype[String, Pure]
  type Topics = Topics.T
  object Topics extends Newtype[String, Pure]
  type Regions = Regions.T
  object Regions extends Newtype[String, Pure]
  type Tags = Tags.T
  object Tags extends Newtype[String, Pure]
  type Summary = Summary.T
  object Summary extends Newtype[String, Pure]
  type CitedByCount = CitedByCount.T
  object CitedByCount extends Newtype[Int, Pure]
  type InfluentialCitations = InfluentialCitations.T
  object InfluentialCitations extends Newtype[Int, Pure]
  type Provenance = Provenance.T
  object Provenance extends Newtype[String, Pure]
  type CalibreId = CalibreId.T
  object CalibreId extends Newtype[String, Pure]
  type OcrMarkdown = OcrMarkdown.T
  object OcrMarkdown extends Newtype[String, Pure]
  type Notes = Notes.T
  object Notes extends Newtype[String, Pure]
  type UpdatedAt = UpdatedAt.T
  object UpdatedAt extends Newtype[String, Pure]

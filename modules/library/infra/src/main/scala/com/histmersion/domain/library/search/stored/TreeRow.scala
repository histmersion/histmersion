package com.histmersion.domain.library.search.stored

import com.augustnagro.magnum.DbCodec
import com.histmersion.domain.catalogue.places.Place
import com.histmersion.domain.kernel.time.Year
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.findings.Finding
import com.histmersion.domain.library.search.{Histogram, Tree}
import com.histmersion.domain.library.sources.Source
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.kernel.boundary.db.TextArrayDb.given

final case class TreeRow(
    finding: Option[Finding.Id],
    citekey: Citekey,
    title: Source.Title,
    start: Option[Year],
    end: Option[Year],
    places: Vector[Place.Id]
) derives DbCodec:
  def row: Tree.Row =
    Tree.Row(
      key = finding.fold(Tree.Key.OfSource(citekey))(Tree.Key.OfFinding(_)),
      citekey = citekey,
      title = title,
      span = Histogram.Span(start = start, end = end),
      places = places.distinct
    )

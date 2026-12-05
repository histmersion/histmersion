package com.histmersion.domain.catalogue.places.stored

import com.augustnagro.magnum.DbCodec
import com.histmersion.domain.catalogue.places.Place
import com.histmersion.domain.kernel.time.Year
import com.histmersion.kernel.boundary.db.NewtypeDb.given

final case class NodeRow(
    id: Place.Id,
    label: Place.Label,
    kind: Place.Kind,
    start: Option[Year],
    end: Option[Year],
    contested: Boolean,
    withdrawn: Boolean
) derives DbCodec:
  def node: Place.Node =
    Place.Node(
      id = id,
      label = label,
      kind = kind,
      span = Place.Span(start = start, end = end),
      standing = if contested then Place.Standing.Contested else Place.Standing.Settled,
      withdrawal = if withdrawn then Place.Withdrawal.Withdrawn else Place.Withdrawal.Current
    )

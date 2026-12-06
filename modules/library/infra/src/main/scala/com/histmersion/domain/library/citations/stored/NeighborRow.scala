package com.histmersion.domain.library.citations.stored

import com.augustnagro.magnum.DbCodec
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.citations.{Edge, Neighbor}
import com.histmersion.domain.library.sources.Source
import com.histmersion.domain.library.sources.stored.SourceRow
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.Schema
import com.histmersion.util.database.stored.StoredCreator

final case class NeighborRow(
    direction: String,
    kind: KindWord,
    other: Edge.Name,
    target: String,
    title: Option[Source.Title],
    status: Option[String],
    creator: String,
    created: Option[Edge.Time]
) derives DbCodec:
  def neighbor: Either[Schema.Column, Neighbor] =
    for
      way <- NeighborRow.direction(direction).toRight(Schema.Column("direction"))
      sort <- kind.kind.toRight(Schema.Column("kind"))
      by <- StoredCreator.read(creator).toRight(Schema.Column("creator"))
      opposite <- target match
        case "source" => listed
        case _        => Right(Neighbor.Other.Unresolved(other))
    yield Neighbor(direction = way, kind = sort, other = opposite, creator = by, created = created)

  private def listed: Either[Schema.Column, Neighbor.Other] =
    for
      citekey <- Citekey.lift.parsed(other).left.map(_ => Schema.Column("dst"))
      named <- title.toRight(Schema.Column("title"))
      standing <- status.flatMap(SourceRow.status).toRight(Schema.Column("status"))
    yield Neighbor.Other.Listed(citekey = citekey, title = named, status = standing)

object NeighborRow:
  def direction(word: String): Option[Neighbor.Direction] = word match
    case "in"  => Some(Neighbor.Direction.In)
    case "out" => Some(Neighbor.Direction.Out)
    case _     => None

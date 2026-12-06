package com.histmersion.domain.library.citations.stored

import com.augustnagro.magnum.DbCodec
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.citations.Cited
import com.histmersion.domain.library.sources.stored.SourceRow
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.Schema

final case class LinkRow(from: SourceRow.Key, to: SourceRow.Key, kind: KindWord) derives DbCodec:
  def link: Either[Schema.Column, Cited.Graph.Link] =
    for
      source <- Citekey.lift.parsed(from).left.map(_ => Schema.Column("src"))
      target <- Citekey.lift.parsed(to).left.map(_ => Schema.Column("dst"))
      sort <- kind.kind.toRight(Schema.Column("kind"))
    yield Cited.Graph.Link(from = source, to = target, kind = sort)

package com.histmersion
package domain.catalogue.events

import domain.catalogue.maptiles.MapTileService
import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems

import com.augustnagro.magnum.Frag

final class TileRead(repository: PostgresEventRepository):
  def tileCandidates(
      query: Event.Query,
      sources: Event.Query.SourceFilter,
      envelope: Frag,
      undated: MapTileService.Undated
  )(using ReadTx): Either[Problems, Frag] =
    repository.tileCandidates(query, sources, envelope, undated)

  def tileRecords(ids: Vector[Event.Id])(using ReadTx): Either[Problems, Vector[Event.Geo]] =
    repository.tileRecords(ids)

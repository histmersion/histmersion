package com.histmersion
package domain.media.assets

import domain.catalogue.maptiles.{MapLayer, MapTileService, TileCell, TileCoord, TileFeatures, TileGrid}
import domain.kernel.database.{ReadTx, Transactor}
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.Newtype
import util.database.{SharedState, SharedTransactor}

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

trait MediaMapLayer extends MapLayer

object MediaMapLayer:
  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]:
    private[media] def asked(value: Kind): Option[Kind] =
      Option(unwrap(value).trim.toLowerCase(Locale.ROOT)).filter(_.nonEmpty).map(carry)
    private[media] def matches(asked: Kind, kind: Option[Asset.Kind]): Boolean =
      kind.exists(value => unwrap(asked) == value.toString.toLowerCase(Locale.ROOT))

  final case class Filter(
      kind: Option[Kind],
      provider: Option[MediaItem.Facet.Key],
      licence: Option[MediaItem.Facet.Key],
      from: Option[Year],
      to: Option[Year]
  ):
    private[media] def includes(asset: Asset): Boolean =
      kind.forall(Kind.matches(_, asset.kind)) && MediaItem.selected(
        origin = asset.origin,
        rights = asset.rights,
        provider = provider,
        licence = licence
      ) &&
        ((from.isEmpty && to.isEmpty) || (asset.period.definition == Asset.Period.Definition.Stated &&
          from.forall(lo => asset.period.end.forall(end => !lo.follows(end))) &&
          to.forall(hi => asset.period.start.forall(start => !start.follows(hi)))))

  object Filter:
    def of(query: MapTileService.Query): Filter = Filter(
      kind = query.events.kind.flatMap(value => Kind.asked(Kind.lift.carried(value))),
      provider = query.provider.flatMap(value => MediaItem.Facet.Key.asked(MediaItem.Facet.Key.lift.carried(value))),
      licence = query.license.flatMap(value => MediaItem.Facet.Key.asked(MediaItem.Facet.Key.lift.carried(value))),
      from = query.events.filter.from,
      to = query.events.filter.to
    )

  trait Projection:
    def candidate(picture: MediaItem.Geo): TileCell.Candidate

  trait Repository:
    def candidates(filter: Filter, envelope: TileCoord.Envelope)(using
        ReadTx
    ): Either[Problems, Vector[TileCell.Candidate]]
    def pictures(keys: Vector[TileCell.Key])(using ReadTx): Either[Problems, Vector[MediaItem.Geo]]

  def apply(transactor: Transactor & SharedTransactor, repository: Repository, projection: Projection): MediaMapLayer =
    Implementation(transactor, repository, projection)

  final private class Implementation(
      transactor: Transactor & SharedTransactor,
      repository: Repository,
      projection: Projection
  ) extends MediaMapLayer:
    def cut(query: MapTileService.Query, coordinate: TileCoord, grid: TileGrid): Either[Problems, TileFeatures] =
      transactor.readOnly {
        for
          candidates <- transactor.read(repository.candidates(Filter.of(query), coordinate.envelope))
          selected = TileCell.selected(coordinate, grid, candidates).map(_._1)
          pictures <- transactor.read(repository.pictures(selected.filter(_.shape == TileCell.Shape.Item).map(_.key)))
          properties = pictures.map(projection.candidate).map(candidate => candidate.key -> candidate.properties).toMap
        yield TileFeatures(
          selected.flatMap(cell =>
            if cell.shape == TileCell.Shape.Item then properties.get(cell.key).map(cell.feature(coordinate.z, _))
            else Some(cell.feature(coordinate.z, Vector.empty))
          )
        )
      }

  final class InMemory[S](state: SharedState[S], memory: AssetService.Memory[S], projection: Projection)
      extends MediaMapLayer:
    override def generation: Option[MapTileService.Version] = Some(
      MapTileService.Version.lift.carried(memory.media(state.get()).generation)
    )
    def cut(query: MapTileService.Query, coordinate: TileCoord, grid: TileGrid): Either[Problems, TileFeatures] =
      state.readOnly {
        val filter = Filter.of(query)
        val kept = memory.media(state.get())
        val pictures = kept.assets.values.toVector
          .filter(filter.includes)
          .flatMap(asset =>
            asset.geometry
              .flatMap(_.position)
              .map(point => MediaItem.Geo(MediaItem.of(asset, Vector.empty), point, asset.period))
          )
        Right(TileCell.cells(coordinate, grid, pictures.map(projection.candidate)))
      }

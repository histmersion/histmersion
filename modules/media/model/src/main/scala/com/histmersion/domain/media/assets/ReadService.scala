package com.histmersion
package domain.media.assets

import domain.kernel.database.{ReadTx, Transactor}
import domain.kernel.entity.Id
import domain.kernel.paging.Paging
import domain.kernel.problem.Problems
import kernel.Like
import util.nonempty.NonEmptyVector

import java.util.concurrent.atomic.AtomicReference

trait ReadService:
  def list(query: MediaItem.Query, paging: Paging): Either[Problems, Paging.Paged[MediaItem]]
  def show(uid: Id[Asset]): Either[Problems, MediaItem]
  def facets: Either[Problems, MediaItem.Facets]
  def geo(query: MediaItem.GeoQuery, limit: Paging.Size): Either[Problems, Vector[MediaItem.Geo]]

object ReadService:
  trait Repository:
    def list(query: MediaItem.Query, paging: Paging)(using ReadTx): Either[Problems, Paging.Paged[MediaItem]]
    def show(uid: Id[Asset])(using ReadTx): Either[Problems, Option[MediaItem]]
    def facets(using ReadTx): Either[Problems, MediaItem.Facets]
    def geo(query: MediaItem.GeoQuery, limit: Paging.Size)(using ReadTx): Either[Problems, Vector[MediaItem.Geo]]

  def apply(transactor: Transactor, repository: Repository): ReadService = Implementation(transactor, repository)

  private def missing(uid: Id[Asset]): Problems = NonEmptyVector.one(Asset.Problem.Missing(uid))

  private def bounds(query: MediaItem.GeoQuery): Either[Problems, Unit] =
    Asset.Period.from(start = query.from, end = query.to).left.map(NonEmptyVector.one(_)).map(_ => ())

  final private class Implementation(transactor: Transactor, repository: Repository) extends ReadService:
    def list(query: MediaItem.Query, paging: Paging): Either[Problems, Paging.Paged[MediaItem]] =
      transactor.read(repository.list(query, paging))

    def show(uid: Id[Asset]): Either[Problems, MediaItem] =
      transactor.read(repository.show(uid)).flatMap(_.toRight(missing(uid)))

    def facets: Either[Problems, MediaItem.Facets] = transactor.read(repository.facets)

    def geo(query: MediaItem.GeoQuery, limit: Paging.Size): Either[Problems, Vector[MediaItem.Geo]] =
      bounds(query).flatMap(_ => transactor.read(repository.geo(query, limit)))

  final class InMemory[S](state: AtomicReference[S], memory: AssetService.Memory[S], folding: Like.Folding)
      extends ReadService:
    def list(query: MediaItem.Query, paging: Paging): Either[Problems, Paging.Paged[MediaItem]] =
      val current = memory.media(state.get())
      Right(
        paging.of(
          current.assets.values.toVector
            .map(MediaItem.of(_, current.pictures))
            .filter(MediaItem.matches(_, query, folding))
            .sortWith((left, right) => MediaItem.precedes(left = left, right = right))
        )
      )

    def show(uid: Id[Asset]): Either[Problems, MediaItem] =
      val current = memory.media(state.get())
      current.assets.get(uid).map(MediaItem.of(_, current.pictures)).toRight(missing(uid))

    def facets: Either[Problems, MediaItem.Facets] =
      val assets = memory.media(state.get()).assets.values.toVector
      Right(
        MediaItem.Facets(
          providers = MediaItem.Facet.counted(assets.map(asset => MediaItem.Facet.Key.provider(asset.origin))),
          licences = MediaItem.Facet.counted(assets.map(asset => MediaItem.Facet.Key.licence(asset.rights.statement)))
        )
      )

    def geo(query: MediaItem.GeoQuery, limit: Paging.Size): Either[Problems, Vector[MediaItem.Geo]] =
      bounds(query).flatMap { _ =>
        val current = memory.media(state.get())
        val found = current.assets.values.toVector
          .filter(asset =>
            asset.geometry.isDefined && query.kind.forall(asset.kind.contains) &&
              MediaItem.selected(asset.origin, asset.rights, provider = query.provider, licence = query.licence) &&
              MediaItem.overlaps(asset.period, query)
          )
          .sortWith { (left, right) =>
            if left.period.start != right.period.start then
              (left.period.start, right.period.start) match
                case (Some(a), Some(b)) => b.follows(a)
                case (Some(_), None)    => true
                case (None, Some(_))    => false
                case (None, None)       => false
            else left.uid.precedes(right.uid)
          }
        limit.first(found).foldLeft[Either[Problems, Vector[MediaItem.Geo]]](Right(Vector.empty)) { (before, asset) =>
          for
            previous <- before
            point <- asset.geometry
              .flatMap(_.position)
              .toRight(NonEmptyVector.one(Asset.Problem.EmptyGeometry(asset.uid)))
          yield previous :+ MediaItem.Geo(MediaItem.of(asset, current.pictures), point, asset.period)
        }
      }

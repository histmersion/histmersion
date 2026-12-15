package com.histmersion
package domain.media

import domain.kernel.database.ReadTx
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.kernel.rights.Licence
import domain.media.assets.{Asset, AssetService, Bytes, Mime, Name, NewFigure}
import domain.media.links.AssetLink
import kernel.Newtype
import util.data.exchange.{Bundle, Carried}
import util.database.SharedState
import util.identity.Record
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

trait MediaExchange:
  def figures(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
      ReadTx
  ): Either[Problems, Vector[MediaExchange.Figure]]
  def links(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
      ReadTx
  ): Either[Problems, Vector[MediaExchange.Link]]
  def bytes(blob: Bundle.Blob, offset: MediaExchange.Offset, chunk: Bundle.Chunk)(using
      ReadTx
  ): Either[Problems, Option[Vector[Byte]]]

object MediaExchange:
  final case class Figure(
      mark: Carried.Mark,
      source: Asset.Source,
      name: Name,
      mime: Mime,
      sha256: Bundle.Digest,
      bytes: Bundle.Bytes,
      width: Option[NewFigure.Width],
      height: Option[NewFigure.Height],
      kind: Option[Asset.Kind],
      caption: Option[Asset.Caption],
      license: Option[Licence.Statement],
      geometry: Option[Asset.Geometry],
      period: Asset.Period
  )

  object Figure:
    def of(asset: Asset): Option[Figure] = asset.origin match
      case Asset.Origin.Source(source, _, _) =>
        Some(
          Figure(
            Carried.Mark(
              Id.lift[Record].carried(asset.uid),
              asset.provenance.origin,
              Bundle.Time.lift.carried(asset.provenance.updated),
              asset.provenance.creator
            ),
            source,
            asset.figure.name,
            asset.figure.mime,
            Bundle.Digest.lift
              .parsed(asset.figure.sha256)
              .fold(refusal => throw IllegalStateException(refusal.toString), identity),
            Bundle.Bytes.lift
              .parsed(Bytes.size(asset.figure.bytes))
              .fold(refusal => throw IllegalStateException(refusal.toString), identity),
            asset.figure.width,
            asset.figure.height,
            asset.kind,
            asset.caption,
            asset.rights.statement,
            asset.geometry,
            asset.period
          )
        )
      case Asset.Origin.Provider(_, _, _, _) => None

  final case class Link(asset: Id[Record], prepared: AssetLink.Prepared)

  type Offset = Offset.T
  object Offset extends Newtype[Int, Pure]:
    def start: Offset = carry(0)
    def advanced(offset: Offset, bytes: Vector[Byte]): Offset = carry(unwrap(offset) + bytes.size)
    private[media] def index(offset: Offset): Int = unwrap(offset)

  trait Repository extends MediaExchange

  def apply(repository: Repository): MediaExchange = Implementation(repository)

  final private class Implementation(repository: Repository) extends MediaExchange:
    def figures(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[Figure]] = repository.figures(scope, after, size)
    def links(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[Link]] = repository.links(scope, after, size)
    def bytes(blob: Bundle.Blob, offset: Offset, chunk: Bundle.Chunk)(using
        ReadTx
    ): Either[Problems, Option[Vector[Byte]]] = repository.bytes(blob, offset, chunk)

  final class InMemory[S](state: SharedState[S], memory: AssetService.Memory[S]) extends MediaExchange:
    def figures(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[Figure]] = Right(
      Bundle.PageSize.first(
        size,
        memory
          .media(state.get())
          .assets
          .values
          .toVector
          .flatMap(Figure.of)
          .filter(value =>
            after.forall(_.precedes(value.mark.uid)) &&
              Bundle.Time.newer(value, value.mark.updated, scope.since).nonEmpty
          )
          .sortWith((a, b) => a.mark.uid.precedes(b.mark.uid))
      )
    )

    def links(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[Link]] =
      val media = memory.media(state.get())
      val figures = media.assets.values.toVector.flatMap(Figure.of)
      val selected = media.links
        .flatMap { link =>
          val prepared = link.prepared
          figures
            .find(value => value.source == prepared.input.source && value.name == prepared.input.name)
            .map(figure => Link(figure.mark.uid, prepared))
        }
        .filter(value =>
          after.forall(_.precedes(Id.lift[Record].carried(value.prepared.uid))) &&
            Bundle.Time.newer(value, Bundle.Time.lift.carried(value.prepared.provenance.updated), scope.since).nonEmpty
        )
        .sortWith((a, b) => a.prepared.uid.precedes(b.prepared.uid))
      Right(Bundle.PageSize.first(size, selected))

    def bytes(blob: Bundle.Blob, offset: Offset, chunk: Bundle.Chunk)(using
        ReadTx
    ): Either[Problems, Option[Vector[Byte]]] =
      val found = memory
        .media(state.get())
        .assets
        .values
        .toVector
        .filter(asset => Figure.of(asset).exists(_.sha256 == blob.sha256))
        .sortWith((a, b) => a.uid.precedes(b.uid))
        .headOption
      found match
        case None                                                           => Right(None)
        case Some(asset) if !Figure.of(asset).exists(_.bytes == blob.bytes) =>
          Left(NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot))
        case Some(asset) =>
          Right(
            Some(
              Bytes
                .vector(asset.figure.bytes)
                .slice(Offset.index(offset), Offset.index(offset) + Count.chunk(chunk))
            )
          )

  private object Count extends Newtype[Int, Pure]:
    private[MediaExchange] def chunk(value: Bundle.Chunk): Int = unwrap(lift.carried(value))

package com.histmersion
package domain.media

import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.entity.{Id, Revision}
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.kernel.rights.{Attribution, Licence}
import domain.media.assets.{Asset, AssetService, Bytes, DisplayedPicture, Mime, Name, NewFigure, Rights}
import domain.media.links.AssetLink
import kernel.Newtype
import util.data.exchange.{Bundle, Carried, Kind}
import util.database.SharedState
import util.identity.{Record, Referable, Tombstone}
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

trait MediaExchange:
  def store(asset: Asset, expected: Option[Revision[Asset]], creator: Creator)(using
      WriteTx,
      Granted.SettingsWrite
  ): Either[Problems, Unit]
  def link(value: AssetLink.Prepared, expected: Option[Bundle.Time], creator: Creator)(using
      WriteTx,
      Granted.SettingsWrite
  ): Either[Problems, Unit]
  def remove(value: Tombstone, expected: Bundle.Time, creator: Creator)(using
      WriteTx,
      Granted.SettingsWrite
  ): Either[Problems, Unit]
  def figures(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
      ReadTx
  ): Either[Problems, Vector[MediaExchange.Figure]]
  def links(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
      ReadTx
  ): Either[Problems, Vector[MediaExchange.Link]]
  def bytes(blob: Bundle.Blob, offset: MediaExchange.Offset, chunk: Bundle.Chunk)(using
      ReadTx
  ): Either[Problems, Option[Vector[Byte]]]
  def pictures(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
      ReadTx
  ): Either[Problems, Vector[MediaExchange.Picture]]
  def displays(using ReadTx): Either[Problems, Vector[MediaExchange.Display]]
  def picture(asset: Asset, expected: Option[Revision[Asset]])(using
      WriteTx,
      Granted.SettingsWrite
  ): Either[Problems, Unit]
  def display(value: MediaExchange.Display)(using WriteTx, Granted.SettingsWrite): Either[Problems, Unit]

object MediaExchange:
  final case class Picture(
      mark: Carried.Mark,
      provider: Asset.Provider,
      key: Asset.Key,
      page: Option[Asset.Url],
      original: Option[Asset.Url],
      name: Name,
      mime: Mime,
      sha256: Bundle.Digest,
      bytes: Bundle.Bytes,
      width: Option[NewFigure.Width],
      height: Option[NewFigure.Height],
      kind: Option[Asset.Kind],
      caption: Option[Asset.Caption],
      rights: Rights,
      geometry: Option[Asset.Geometry],
      period: Asset.Period,
      retrieved: Option[Asset.Retrieved],
      created: Option[Asset.Time]
  ) derives CanEqual

  object Picture:
    def of(asset: Asset): Option[Picture] = asset.origin match
      case Asset.Origin.Source(_, _, _)                         => None
      case Asset.Origin.Provider(provider, key, page, original) =>
        Some(
          Picture(
            Carried.Mark(
              Id.lift[Record].carried(asset.uid),
              asset.provenance.origin,
              Bundle.Time.lift.carried(asset.provenance.updated),
              asset.provenance.creator
            ),
            provider,
            key,
            page = page,
            original = original,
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
            asset.rights,
            asset.geometry,
            asset.period,
            asset.retrieved,
            asset.provenance.created
          )
        )

  final case class Display(picture: DisplayedPicture, created: Asset.Time) derives CanEqual

  def carried(existing: Asset, incoming: Asset): Asset =
    val origin = (existing.origin, incoming.origin) match
      case (Asset.Origin.Source(_, page, original), Asset.Origin.Source(source, offeredPage, offeredOriginal)) =>
        Asset.Origin.Source(source, page = offeredPage.orElse(page), original = offeredOriginal.orElse(original))
      case (_, origin) => origin
    incoming
      .modify(_.origin)
      .setTo(origin)
      .modify(_.provenance.creator)
      .setTo(existing.provenance.creator)
      .modify(_.provenance.created)
      .setTo(existing.provenance.created)
      .modify(_.rights.url)
      .using(_.orElse(existing.rights.url))
      .modify(_.rights.author)
      .using(_.orElse(existing.rights.author))
      .modify(_.rights.credit)
      .using(_.orElse(existing.rights.credit))
      .modify(_.thumbnail)
      .setTo(if existing.figure.sha256 == incoming.figure.sha256 then existing.thumbnail else None)
      .modify(_.retrieved)
      .using(_.orElse(existing.retrieved))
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
      period: Asset.Period,
      page: Option[Asset.Url],
      original: Option[Asset.Url],
      licenceUrl: Option[Licence.Url],
      author: Option[Attribution.Author],
      credit: Option[Attribution.Credit],
      retrieved: Option[Asset.Retrieved]
  )

  object Figure:
    def of(asset: Asset): Option[Figure] = asset.origin match
      case Asset.Origin.Source(source, page, original) =>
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
            asset.period,
            page = page,
            original = original,
            licenceUrl = asset.rights.url,
            author = asset.rights.author,
            credit = asset.rights.credit,
            retrieved = asset.retrieved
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
    def store(asset: Asset, expected: Option[Revision[Asset]], creator: Creator)(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, Unit] =
      repository.store(asset, expected, creator)
    def link(value: AssetLink.Prepared, expected: Option[Bundle.Time], creator: Creator)(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, Unit] =
      repository.link(value, expected, creator)
    def remove(value: Tombstone, expected: Bundle.Time, creator: Creator)(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, Unit] =
      repository.remove(value, expected, creator)
    def figures(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[Figure]] = repository.figures(scope, after, size)
    def links(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[Link]] = repository.links(scope, after, size)
    def bytes(blob: Bundle.Blob, offset: Offset, chunk: Bundle.Chunk)(using
        ReadTx
    ): Either[Problems, Option[Vector[Byte]]] = repository.bytes(blob, offset, chunk)
    def pictures(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[Picture]] = repository.pictures(scope, after, size)
    def displays(using ReadTx): Either[Problems, Vector[Display]] = repository.displays
    def picture(asset: Asset, expected: Option[Revision[Asset]])(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, Unit] = repository.picture(asset, expected)
    def display(value: Display)(using WriteTx, Granted.SettingsWrite): Either[Problems, Unit] =
      repository.display(value)

  final class InMemory[S](state: SharedState[S], memory: AssetService.Memory[S]) extends MediaExchange:
    def store(asset: Asset, expected: Option[Revision[Asset]], creator: Creator)(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, Unit] = state.joined {
      val _ = creator
      val before = state.get()
      val media = memory.media(before)
      val held = media.assets.get(asset.uid)
      if held.map(_.revision) != expected then Left(NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot))
      else
        asset.origin match
          case Asset.Origin.Provider(_, _, _, _) => Left(NonEmptyVector.one(Bundle.Refused.InvalidPage))
          case Asset.Origin.Source(source, _, _) =>
            for
              _ <- Either.cond(
                held.forall(_.origin match
                  case Asset.Origin.Source(_, _, _)      => true
                  case Asset.Origin.Provider(_, _, _, _) => false),
                (),
                NonEmptyVector.one(Bundle.Refused.InvalidPage)
              )
              _ <- memory.admitted(before, source)
              _ <- Either.cond(
                !media.assets.values.exists(value =>
                  value.uid != asset.uid && value.origin.belongsTo(source) && value.figure.name == asset.figure.name
                ),
                (),
                NonEmptyVector.one(Asset.Problem.Conflict(asset.uid))
              )
            yield
              val saved = held.fold(asset)(old => carried(existing = old, incoming = asset))
              val linked = held.fold(media.links) { previous =>
                previous.origin match
                  case Asset.Origin.Provider(_, _, _, _)    => media.links
                  case Asset.Origin.Source(oldSource, _, _) =>
                    media.links.map { link =>
                      if link.prepared.input.source != oldSource || link.prepared.input.name != previous.figure.name
                      then link
                      else
                        link
                          .modify(_.prepared.input.source)
                          .setTo(source)
                          .modify(_.prepared.input.name)
                          .setTo(saved.figure.name)
                    }
              }
              state.set(
                memory.updated(
                  before,
                  media
                    .modify(_.assets)
                    .using(_.updated(asset.uid, saved))
                    .modify(_.links)
                    .setTo(linked)
                    .after(media)
                )
              )
    }
    def link(value: AssetLink.Prepared, expected: Option[Bundle.Time], creator: Creator)(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, Unit] = state.joined {
      val _ = creator
      val before = state.get()
      val media = memory.media(before)
      val old = media.links.find(_.prepared.uid == value.uid)
      if old.map(row => Bundle.Time.lift.carried(row.prepared.provenance.updated)) != expected then
        Left(NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot))
      else if !media.assets.values.exists(asset =>
          asset.origin.belongsTo(value.input.source) && asset.figure.name == value.input.name
        )
      then Left(NonEmptyVector.one(Bundle.Refused.InvalidPage))
      else
        val number = old.fold(AssetLink.Number.next(media.lastLink))(_.number)
        val saved = old.fold(value)(previous =>
          value
            .modify(_.provenance.creator)
            .setTo(previous.prepared.provenance.creator)
            .modify(_.provenance.created)
            .setTo(previous.prepared.provenance.created)
        )
        val next = media
          .modify(_.links)
          .using(_.filterNot(_.prepared.uid == value.uid) :+ AssetLink(number, saved))
          .modify(_.lastLink)
          .setTo(if old.isEmpty then number else media.lastLink)
        state.set(memory.updated(before, next))
        Right(())
    }
    def remove(value: Tombstone, expected: Bundle.Time, creator: Creator)(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, Unit] = state.joined {
      val _ = creator
      val before = state.get()
      val media = memory.media(before)
      val uid = Id.lift[Asset].carried(value.record)
      val at = Referable.Removed.lift.carried(value.deleted)
      val known =
        if value.kind == Kind.Asset.record then
          media.assets.get(uid).map(asset => Bundle.Time.lift.carried(asset.provenance.updated))
        else if value.kind == Kind.AssetLink.record then
          media.links
            .find(row => Id.lift[Record].carried(row.prepared.uid) == value.record)
            .map(row => Bundle.Time.lift.carried(row.prepared.provenance.updated))
        else None
      if !known.contains(expected) then Left(NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot))
      else
        val removedLinks = media.assets
          .get(uid)
          .toVector
          .flatMap { asset =>
            media.links.filter(link =>
              asset.origin.belongsTo(link.prepared.input.source) && asset.figure.name == link.prepared.input.name
            )
          }
          .map(link => Id.lift[Record].carried(link.prepared.uid))
          .toSet
        val next =
          if value.kind == Kind.Asset.record then
            media
              .modify(_.assets)
              .using(_ - uid)
              .modify(_.links)
              .using(_.filterNot(link => removedLinks(Id.lift[Record].carried(link.prepared.uid))))
              .modify(_.removed)
              .using(_ ++ removedLinks.map(_ -> at))
          else
            media.modify(_.links).using(_.filterNot(link => Id.lift[Record].carried(link.prepared.uid) == value.record))
        state.set(memory.updated(before, next.modify(_.removed).using(_.updated(value.record, at)).after(media)))
        Right(())
    }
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
        .filter(asset => described(asset).exists(_._1 == blob.sha256))
        .sortWith((a, b) => a.uid.precedes(b.uid))
        .headOption
      found match
        case None                                                        => Right(None)
        case Some(asset) if !described(asset).exists(_._2 == blob.bytes) =>
          Left(NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot))
        case Some(asset) =>
          Right(
            Some(
              Bytes
                .vector(asset.figure.bytes)
                .slice(Offset.index(offset), Offset.index(offset) + Count.chunk(chunk))
            )
          )

    private def described(asset: Asset): Option[(Bundle.Digest, Bundle.Bytes)] =
      Figure
        .of(asset)
        .map(figure => figure.sha256 -> figure.bytes)
        .orElse(Picture.of(asset).map(picture => picture.sha256 -> picture.bytes))

    def pictures(scope: Bundle.Scope, after: Option[Id[Record]], size: Bundle.PageSize)(using
        ReadTx
    ): Either[Problems, Vector[Picture]] = Right(
      Bundle.PageSize.first(
        size,
        memory
          .media(state.get())
          .assets
          .values
          .toVector
          .flatMap(Picture.of)
          .filter(value =>
            after.forall(_.precedes(value.mark.uid)) &&
              Bundle.Time.newer(value, value.mark.updated, scope.since).nonEmpty
          )
          .sortWith((a, b) => a.mark.uid.precedes(b.mark.uid))
      )
    )

    def displays(using ReadTx): Either[Problems, Vector[Display]] =
      val media = memory.media(state.get())
      Right(
        media.pictures.flatMap(picture =>
          media.assets.get(picture.asset).map(asset => Display(picture, asset.provenance.updated))
        )
      )

    def picture(asset: Asset, expected: Option[Revision[Asset]])(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, Unit] = state.joined {
      val before = state.get()
      val media = memory.media(before)
      val held = media.assets.get(asset.uid)
      if held.map(_.revision) != expected then Left(NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot))
      else if Picture.of(asset).isEmpty || held.exists(Picture.of(_).isEmpty) then
        Left(NonEmptyVector.one(Bundle.Refused.InvalidPage))
      else
        state.set(memory.updated(before, media.modify(_.assets).using(_.updated(asset.uid, asset)).after(media)))
        Right(())
    }

    def display(value: Display)(using WriteTx, Granted.SettingsWrite): Either[Problems, Unit] = state.joined {
      val before = state.get()
      val media = memory.media(before)
      if !media.assets.contains(value.picture.asset) then Left(NonEmptyVector.one(Bundle.Refused.InvalidPage))
      else
        val picture = value.picture
        val kept = media.pictures.filterNot(held =>
          held.asset == picture.asset && held.target == picture.target && held.role == picture.role
        )
        state.set(memory.updated(before, media.modify(_.pictures).setTo(kept :+ picture).after(media)))
        Right(())
    }

  private object Count extends Newtype[Int, Pure]:
    private[MediaExchange] def chunk(value: Bundle.Chunk): Int = unwrap(lift.carried(value))

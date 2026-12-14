package com.histmersion
package domain.media.assets

import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, Transactor}
import domain.kernel.entity.{Id, Revision}
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import util.database.SharedState
import util.database.SharedTransactor
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

import scala.annotation.tailrec

trait PictureService:
  def known(provider: Asset.Provider, keys: Vector[Asset.Key]): Either[Problems, Map[Asset.Key, Asset.Known]]
  def save(picture: ProviderAsset, target: PictureTarget, expected: Option[Revision[Asset]], creator: Creator)(using
      Granted.MediaWrite
  ): Either[Problems, Asset.Saved]
  def refreshRights(uid: Id[Asset], expected: Revision[Asset], rights: Rights, creator: Creator)(using
      Granted.MediaWrite
  ): Either[Problems, Asset]
  def setThumbnail(uid: Id[Asset], expected: Revision[Asset], thumbnail: NewFigure, creator: Creator)(using
      Granted.MediaWrite
  ): Either[Problems, Asset]
  def file(uid: Id[Asset]): Either[Problems, NewFigure]
  def thumbnail(uid: Id[Asset]): Either[Problems, NewFigure]

object PictureService:
  def apply(
      transactor: Transactor & SharedTransactor,
      assets: Asset.Repository,
      sources: SourceFacts,
      targets: TargetFacts,
      site: AssetService.Site
  ): PictureService = Implementation(transactor, assets, sources, targets, site)

  private def missing(problem: Asset.Problem): Problems = NonEmptyVector.one(problem)

  private def prepared(picture: ProviderAsset, site: AssetService.Site, creator: Creator): Asset =
    val at = Asset.Time.of(site.clock)
    Asset(
      uid = site.ids.next[Asset](),
      revision = Asset.revision(at),
      origin =
        Asset.Origin.Provider(picture.provider, picture.key, page = Some(picture.page), original = picture.original),
      figure = picture.figure,
      kind = picture.kind,
      caption = None,
      rights = picture.rights,
      period = Asset.Period.open,
      geometry = None,
      thumbnail = picture.thumbnail.map(_.modify(_.name).setTo(picture.figure.name)),
      retrieved = Some(Asset.Retrieved.lift.carried(at)),
      provenance = Asset.Provenance(creator = creator, created = Some(at), updated = at, origin = site.origin)
    )

  private def saved(
      previous: Option[Asset],
      incoming: Asset,
      expected: Option[Revision[Asset]],
      location: TargetFacts.Location
  ): Either[Problems, Asset.Saved] =
    previous match
      case None if expected.isEmpty =>
        Right(
          Asset.Saved(
            incoming.modify(_.period).setTo(location.period).modify(_.geometry).setTo(location.geometry),
            Asset.Saved.Change.Inserted
          )
        )
      case Some(stored) if expected.contains(stored.revision) =>
        val updated = stored
          .modify(_.origin)
          .setTo(incoming.origin)
          .modify(_.figure)
          .setTo(incoming.figure)
          .modify(_.kind)
          .setTo(stored.kind.orElse(incoming.kind))
          .modify(_.rights)
          .setTo(incoming.rights)
          .modify(_.thumbnail)
          .setTo(incoming.thumbnail)
          .modify(_.retrieved)
          .setTo(incoming.retrieved)
          .modify(_.geometry)
          .setTo(stored.geometry.orElse(location.geometry))
          .modify(_.period)
          .setTo(if stored.period == Asset.Period.open then location.period else stored.period)
          .modify(_.revision)
          .setTo(stored.revision.next)
          .modify(_.provenance.updated)
          .setTo(incoming.provenance.updated)
        Right(Asset.Saved(updated, Asset.Saved.Change.Updated))
      case _ => Left(missing(Asset.Problem.Conflict(previous.fold(incoming.uid)(_.uid))))

  private def checked(asset: Asset, expected: Revision[Asset], at: Asset.Time)(
      changed: Asset => Asset
  ): Either[Problems, Asset] =
    if asset.revision != expected then Left(missing(Asset.Problem.Conflict(asset.uid)))
    else Right(changed(asset).modify(_.revision).setTo(asset.revision.next).modify(_.provenance.updated).setTo(at))

  private def thumb(asset: Asset): Either[Problems, NewFigure] =
    asset.thumbnail match
      case Some(thumbnail) => Right(thumbnail)
      case None            =>
        asset.origin match
          case Asset.Origin.Source(_, _, _) => Right(asset.figure)
          case Asset.Origin.Provider(provider, _, _, _)
              if provider == Asset.Provider("calibre") || provider == Asset.Provider("open-library") =>
            Right(asset.figure)
          case Asset.Origin.Provider(_, _, _, _) => Left(missing(Asset.Problem.MissingThumbnail(asset.uid)))

  final private class Implementation(
      transactor: Transactor & SharedTransactor,
      assets: Asset.Repository,
      sources: SourceFacts,
      targets: TargetFacts,
      site: AssetService.Site
  ) extends PictureService:
    private def asset(uid: Id[Asset])(using ReadTx): Either[Problems, Asset] =
      assets.find(uid).flatMap(_.toRight(missing(Asset.Problem.Missing(uid))))

    def known(provider: Asset.Provider, keys: Vector[Asset.Key]): Either[Problems, Map[Asset.Key, Asset.Known]] =
      transactor.read(assets.known(provider, keys))

    def save(picture: ProviderAsset, target: PictureTarget, expected: Option[Revision[Asset]], creator: Creator)(using
        Granted.MediaWrite
    ): Either[Problems, Asset.Saved] =
      val incoming = prepared(picture, site, creator)
      transactor.atomically {
        transactor.write {
          for
            location <- target match
              case PictureTarget.Source(source) =>
                sources.current(source).flatMap(sources.locked).map(_ => TargetFacts.Location(Asset.Period.open, None))
              case PictureTarget.Place(_) | PictureTarget.Event(_) => targets.current(target)
            previous <- assets.provider(picture.provider, picture.key)
            next <- saved(previous, incoming, expected, location)
            stored <- previous match
              case None           => assets.insert(next.asset)
              case Some(previous) => assets.rewrite(next.asset, previous.revision)
          yield next.modify(_.asset).setTo(stored)
        }
      }

    private def changed(uid: Id[Asset], expected: Revision[Asset])(change: Asset => Asset): Either[Problems, Asset] =
      val at = Asset.Time.of(site.clock)
      transactor.write {
        for
          previous <- asset(uid)
          next <- checked(previous, expected, at)(change)
          stored <- assets.rewrite(next, expected)
        yield stored
      }

    def refreshRights(uid: Id[Asset], expected: Revision[Asset], rights: Rights, creator: Creator)(using
        Granted.MediaWrite
    ): Either[Problems, Asset] =
      val at = Asset.Retrieved.lift.carried(Asset.Time.of(site.clock))
      changed(uid, expected)(_.modify(_.rights).setTo(rights).modify(_.retrieved).setTo(Some(at)))

    def setThumbnail(uid: Id[Asset], expected: Revision[Asset], thumbnail: NewFigure, creator: Creator)(using
        Granted.MediaWrite
    ): Either[Problems, Asset] =
      changed(uid, expected)(asset =>
        asset.modify(_.thumbnail).setTo(Some(thumbnail.modify(_.name).setTo(asset.figure.name)))
      )

    def file(uid: Id[Asset]): Either[Problems, NewFigure] = transactor.read(asset(uid)).map(_.figure)
    def thumbnail(uid: Id[Asset]): Either[Problems, NewFigure] = transactor.read(asset(uid)).flatMap(thumb)

  final class InMemory[S](
      state: SharedState[S],
      memory: AssetService.Memory[S],
      targets: TargetFacts.Memory[S],
      site: AssetService.Site
  ) extends PictureService:
    private def asset(current: S, uid: Id[Asset]): Either[Problems, Asset] =
      memory.media(current).assets.get(uid).toRight(missing(Asset.Problem.Missing(uid)))

    @tailrec private def changed[A](change: S => Either[Problems, (S, A)]): Either[Problems, A] =
      val before = state.get()
      change(before) match
        case Left(problems)         => Left(problems)
        case Right((after, result)) =>
          if state.compareAndSet(before = before, after = after) then Right(result) else changed(change)

    def known(provider: Asset.Provider, keys: Vector[Asset.Key]): Either[Problems, Map[Asset.Key, Asset.Known]] = {
      val current = memory.media(state.get())
      Right(current.assets.values.toVector.flatMap { asset =>
        asset.origin match
          case Asset.Origin.Provider(owner, key, _, _) if owner == provider && keys.contains(key) =>
            Some(key -> Asset.Known(asset.uid, asset.revision, asset.rights))
          case Asset.Origin.Provider(_, _, _, _) | Asset.Origin.Source(_, _, _) => None
      }.toMap)
    }

    def save(picture: ProviderAsset, target: PictureTarget, expected: Option[Revision[Asset]], creator: Creator)(using
        Granted.MediaWrite
    ): Either[Problems, Asset.Saved] =
      state.atomically {
        val incoming = prepared(picture, site, creator);
        changed { before =>
          for
            location <- target match
              case PictureTarget.Source(source) =>
                memory.current(before, source).map(_ => TargetFacts.Location(Asset.Period.open, None))
              case PictureTarget.Place(_) | PictureTarget.Event(_) => targets.current(before, target)
            media = memory.media(before)
            previous = media.assets.values.find(_.origin match
              case Asset.Origin.Provider(provider, key, _, _) => provider == picture.provider && key == picture.key
              case Asset.Origin.Source(_, _, _)               => false)
            next <- saved(previous, incoming, expected, location)
          yield memory.updated(before, media.modify(_.assets).using(_.updated(next.asset.uid, next.asset))) -> next
        }
      }

    private def edited(uid: Id[Asset], expected: Revision[Asset])(change: Asset => Asset): Either[Problems, Asset] =
      val at = Asset.Time.of(site.clock)
      changed { before =>
        for
          previous <- asset(before, uid)
          next <- checked(previous, expected, at)(change)
          media = memory.media(before).modify(_.assets).using(_.updated(uid, next))
        yield memory.updated(before, media) -> next
      }

    def refreshRights(uid: Id[Asset], expected: Revision[Asset], rights: Rights, creator: Creator)(using
        Granted.MediaWrite
    ): Either[Problems, Asset] =
      state.joined {
        val at = Asset.Retrieved.lift.carried(Asset.Time.of(site.clock))
        edited(uid, expected)(_.modify(_.rights).setTo(rights).modify(_.retrieved).setTo(Some(at)))
      }

    def setThumbnail(uid: Id[Asset], expected: Revision[Asset], thumbnail: NewFigure, creator: Creator)(using
        Granted.MediaWrite
    ): Either[Problems, Asset] =
      state.joined {
        edited(uid, expected)(asset =>
          asset.modify(_.thumbnail).setTo(Some(thumbnail.modify(_.name).setTo(asset.figure.name)))
        )
      }

    def file(uid: Id[Asset]): Either[Problems, NewFigure] =
      asset(state.get(), uid).map(_.figure)
    def thumbnail(uid: Id[Asset]): Either[Problems, NewFigure] =
      asset(state.get(), uid).flatMap(thumb)

package com.histmersion
package domain.media.assets

import domain.kernel.creator.Creator
import domain.kernel.database.{ReadTx, Transactor, WriteTx}
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import util.database.SharedState
import util.database.SharedTransactor
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

import scala.annotation.tailrec

trait DisplayService:
  def links(uid: Id[Asset]): Either[Problems, Vector[DisplayedPicture]]
  def displayed(target: PictureTarget, role: Option[MediaRole]): Either[Problems, Vector[DisplayedPicture]]
  def sourcePicture(source: Asset.Source, role: MediaRole): Either[Problems, Option[Asset]]
  def display(picture: DisplayedPicture, creator: Creator)(using
      Granted.MediaWrite
  ): Either[Problems, DisplayedPicture.Change]
  def setSourcePicture(
      source: Asset.Source,
      uid: Id[Asset],
      role: MediaRole,
      property: Option[DisplayedPicture.Property],
      creator: Creator
  )(using Granted.MediaWrite): Either[Problems, DisplayedPicture]

object DisplayService:
  def apply(
      transactor: Transactor & SharedTransactor,
      assets: Asset.Repository,
      pictures: DisplayedPicture.Repository,
      sources: SourceFacts,
      targets: TargetFacts,
      site: AssetService.Site
  ): DisplayService =
    Implementation(transactor, assets, pictures, sources, targets, site)

  private def missing(uid: Id[Asset]): Problems = NonEmptyVector.one(Asset.Problem.Missing(uid))

  final private class Implementation(
      transactor: Transactor & SharedTransactor,
      assets: Asset.Repository,
      pictures: DisplayedPicture.Repository,
      sources: SourceFacts,
      targets: TargetFacts,
      site: AssetService.Site
  ) extends DisplayService:
    private def asset(uid: Id[Asset])(using ReadTx): Either[Problems, Asset] =
      assets.find(uid).flatMap(_.toRight(missing(uid)))

    private def target(wanted: PictureTarget)(using ReadTx): Either[Problems, PictureTarget] = wanted match
      case PictureTarget.Source(source)                    => sources.current(source).map(PictureTarget.Source(_))
      case PictureTarget.Place(_) | PictureTarget.Event(_) => targets.current(wanted).map(_ => wanted)

    private def locked(uid: Id[Asset], wanted: PictureTarget)(using WriteTx): Either[Problems, Asset] =
      for
        before <- asset(uid)
        origin = before.origin match
          case Asset.Origin.Source(source, _, _) => Some(source)
          case Asset.Origin.Provider(_, _, _, _) => None
        destination = wanted match
          case PictureTarget.Source(source)                    => Some(source)
          case PictureTarget.Place(_) | PictureTarget.Event(_) => None
        keys <- Vector(origin, destination).flatten
          .foldLeft[Either[Problems, Vector[Asset.Source]]](Right(Vector.empty)) { (read, key) =>
            for
              previous <- read
              current <- sources.current(key)
            yield previous :+ current
          }
        _ <- keys.distinct.sorted.foldLeft[Either[Problems, Unit]](Right(()))((before, key) =>
          before.flatMap(_ => sources.locked(key).map(_ => ()))
        )
        stored <- assets.locked(uid)
      yield stored

    def links(uid: Id[Asset]): Either[Problems, Vector[DisplayedPicture]] =
      transactor.read(asset(uid).flatMap(_ => pictures.links(uid)))

    def displayed(wanted: PictureTarget, role: Option[MediaRole]): Either[Problems, Vector[DisplayedPicture]] =
      transactor.readOnly(transactor.read(target(wanted).flatMap(pictures.displayed(_, role))))

    def sourcePicture(source: Asset.Source, role: MediaRole): Either[Problems, Option[Asset]] =
      transactor.read {
        for
          key <- sources.current(source)
          found <- pictures.displayed(PictureTarget.Source(key), Some(role))
          picture <- found.headOption match
            case None          => Right(None)
            case Some(picture) => asset(picture.asset).map(Some(_))
        yield picture
      }

    def display(picture: DisplayedPicture, creator: Creator)(using
        Granted.MediaWrite
    ): Either[Problems, DisplayedPicture.Change] =
      val at = Asset.Time.of(site.clock)
      transactor.atomically {
        transactor.write {
          for
            _ <- locked(picture.asset, picture.target)
            current <- target(picture.target)
            result <- pictures.write(picture.modify(_.target).setTo(current), at)
          yield result
        }
      }

    def setSourcePicture(
        source: Asset.Source,
        uid: Id[Asset],
        role: MediaRole,
        property: Option[DisplayedPicture.Property],
        creator: Creator
    )(using Granted.MediaWrite): Either[Problems, DisplayedPicture] =
      val at = Asset.Time.of(site.clock)
      transactor.write {
        for
          _ <- locked(uid, PictureTarget.Source(source))
          key <- sources.current(source)
          selected <- pictures.choose(key, uid, role, property, at)
        yield selected
      }

  final class InMemory[S](state: SharedState[S], memory: AssetService.Memory[S], targets: TargetFacts.Memory[S])
      extends DisplayService:
    private def asset(current: S, uid: Id[Asset]): Either[Problems, Asset] =
      memory.media(current).assets.get(uid).toRight(missing(uid))

    private def target(current: S, wanted: PictureTarget): Either[Problems, PictureTarget] = wanted match
      case PictureTarget.Source(source) => memory.current(current, source).map(PictureTarget.Source(_))
      case PictureTarget.Place(_) | PictureTarget.Event(_) => targets.current(current, wanted).map(_ => wanted)

    @tailrec private def changed[A](change: S => Either[Problems, (S, A)]): Either[Problems, A] =
      val before = state.get()
      change(before) match
        case Left(problems)         => Left(problems)
        case Right((after, result)) =>
          if state.compareAndSet(before = before, after = after) then Right(result) else changed(change)

    def links(uid: Id[Asset]): Either[Problems, Vector[DisplayedPicture]] = {
      val current = state.get()
      asset(current, uid).map(_ => DisplayedPicture.ordered(memory.media(current).pictures.filter(_.asset == uid)))
    }

    def displayed(wanted: PictureTarget, role: Option[MediaRole]): Either[Problems, Vector[DisplayedPicture]] =
      state.readOnly {
        val current = state.get();
        target(current, wanted).map(found =>
          DisplayedPicture.ordered(
            memory
              .media(current)
              .pictures
              .filter(picture => picture.target == found && role.forall(_ == picture.role))
          )
        )
      }

    def sourcePicture(source: Asset.Source, role: MediaRole): Either[Problems, Option[Asset]] = {
      val current = state.get();
      for
        key <- memory.current(current, source)
        found = DisplayedPicture.ordered(
          memory
            .media(current)
            .pictures
            .filter(picture => picture.target == PictureTarget.Source(key) && picture.role == role)
        )
        selected <- found.headOption match
          case None          => Right(None)
          case Some(picture) => asset(current, picture.asset).map(Some(_))
      yield selected
    }

    def display(picture: DisplayedPicture, creator: Creator)(using
        Granted.MediaWrite
    ): Either[Problems, DisplayedPicture.Change] =
      state.atomically {
        changed { before =>
          for
            _ <- asset(before, picture.asset)
            current <- target(before, picture.target)
            media = memory.media(before)
            incoming = picture.modify(_.target).setTo(current)
            previous = media.pictures.find(existing => DisplayedPicture.same(left = existing, right = incoming))
            merged = incoming.modify(_.basis).setTo(incoming.basis.orElse(previous.flatMap(_.basis)))
            updated = previous.fold(media.pictures :+ merged)(_ =>
              media.pictures.map { existing =>
                if DisplayedPicture.same(left = existing, right = incoming) then merged else existing
              }
            )
          yield memory.updated(before, media.modify(_.pictures).setTo(updated)) ->
            (if previous.isEmpty then DisplayedPicture.Change.Inserted else DisplayedPicture.Change.Updated)
        }
      }

    def setSourcePicture(
        source: Asset.Source,
        uid: Id[Asset],
        role: MediaRole,
        property: Option[DisplayedPicture.Property],
        creator: Creator
    )(using Granted.MediaWrite): Either[Problems, DisplayedPicture] =
      state.joined {
        changed { before =>
          for
            _ <- asset(before, uid)
            key <- memory.current(before, source)
            media = memory.media(before)
            target = PictureTarget.Source(key)
            previous = media.pictures.find(picture =>
              picture.asset == uid && picture.target == target && picture.role == role
            )
            next = previous.fold(DisplayedPicture(uid, target, role, property, None, DisplayedPicture.Rank(0), None))(
              _.modify(_.property).setTo(property)
            )
            kept = media.pictures.filterNot(picture => picture.target == target && picture.role == role)
          yield memory.updated(before, media.modify(_.pictures).setTo(kept :+ next)) -> next
        }
      }

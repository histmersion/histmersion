package com.histmersion
package domain.media.imports

import domain.catalogue.places.PictureCategoryService
import domain.kernel.creator.Creator
import domain.kernel.entity.{Id, Revision}
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.media.assets.{
  Asset,
  DisplayedPicture,
  DisplayService,
  MediaRole,
  PictureService,
  PictureTarget,
  ProviderAsset,
  Rights
}
import util.database.{SharedState, SharedTransactor}
import util.nonempty.NonEmptyVector

import io.scalaland.chimney.dsl.*

trait MediaStore:
  def known(provider: Asset.Provider, keys: Vector[Asset.Key]): Either[Problems, Map[Asset.Key, Asset.Known]]
  def commit(part: MediaStore.Part, creator: Creator)(using Granted.MediaWrite): Either[Problems, MediaStore.Written]

object MediaStore:
  final case class Link(
      key: Asset.Key,
      target: PictureTarget,
      role: MediaRole,
      property: Option[DisplayedPicture.Property],
      item: Option[DisplayedPicture.Item],
      rank: DisplayedPicture.Rank,
      basis: Option[DisplayedPicture.Basis]
  )

  enum Picture:
    case Save(value: ProviderAsset, target: PictureTarget)
    case Refresh(key: Asset.Key, uid: Id[Asset], expected: Revision[Asset], rights: Rights)
    case Reuse(key: Asset.Key, uid: Id[Asset])

  final case class Check(target: PictureTarget, qid: Option[ImportCheck.Qid])
  final case class Part(
      provider: Asset.Provider,
      pictures: Vector[Picture],
      links: Vector[Link],
      answered: Vector[Check],
      categories: Vector[PictureCategoryService.Category] = Vector.empty
  )
  final case class Written(
      saved: Vector[Asset.Saved],
      linked: Vector[DisplayedPicture.Change],
      categories: Vector[PictureCategoryService.Change]
  )

  final private case class Stored(uids: Map[Asset.Key, Id[Asset]], assets: Vector[Asset.Saved])

  def apply(
      transactor: SharedTransactor,
      pictures: PictureService,
      displays: DisplayService,
      imports: ImportService,
      categories: PictureCategoryService
  ): MediaStore = Implementation(transactor, pictures, displays, imports, categories)

  private def publish(
      part: Part,
      creator: Creator,
      pictures: PictureService,
      displays: DisplayService,
      imports: ImportService,
      categories: PictureCategoryService
  )(using Granted.MediaWrite): Either[Problems, Written] =
    for
      saved <- part.pictures.foldLeft[Either[Problems, Stored]](
        Right(Stored(Map.empty, Vector.empty))
      ) { (previous, picture) =>
        previous.flatMap { stored =>
          picture match
            case Picture.Save(value, target) =>
              pictures.known(value.provider, Vector(value.key)).flatMap { known =>
                known.get(value.key) match
                  case Some(existing) => Right(Stored(stored.uids.updated(value.key, existing.uid), stored.assets))
                  case None           =>
                    pictures
                      .save(value, target, None, creator)
                      .map(saved => Stored(stored.uids.updated(value.key, saved.asset.uid), stored.assets :+ saved))
              }
            case Picture.Refresh(key, uid, expected, rights) =>
              pictures
                .refreshRights(uid, expected, rights, creator)
                .map(asset =>
                  Stored(stored.uids.updated(key, uid), stored.assets :+ Asset.Saved(asset, Asset.Saved.Change.Updated))
                )
            case Picture.Reuse(key, uid) => Right(Stored(stored.uids.updated(key, uid), stored.assets))
        }
      }
      linked <- part.links.foldLeft[Either[Problems, Vector[DisplayedPicture.Change]]](Right(Vector.empty)) {
        (previous, link) =>
          previous.flatMap { written =>
            saved.uids.get(link.key).toRight(NonEmptyVector.one(Asset.Problem.MissingTarget(link.target))).flatMap {
              uid =>
                val picture = link.into[DisplayedPicture].withFieldConst(_.asset, uid).withFieldUnused(_.key).transform
                displays.display(picture, creator).map(written :+ _)
            }
          }
      }
      _ <- part.answered.distinct.foldLeft[Either[Problems, Unit]](Right(())) { (previous, check) =>
        previous.flatMap { _ =>
          val keys = part.links.filter(_.target == check.target).map(_.key)
          imports.checked(part.provider, check.target, ImportCheck.Count.of(keys), check.qid, creator)
        }
      }
      writtenCategories <- part.categories.distinct
        .foldLeft[Either[Problems, Vector[PictureCategoryService.Change]]](Right(Vector.empty)) { (previous, category) =>
          previous.flatMap(written => categories.add(category, creator).map(written :+ _))
        }
    yield Written(saved.assets, linked, writtenCategories)

  final private class Implementation(
      transactor: SharedTransactor,
      pictures: PictureService,
      displays: DisplayService,
      imports: ImportService,
      categories: PictureCategoryService
  ) extends MediaStore:
    def known(provider: Asset.Provider, keys: Vector[Asset.Key]): Either[Problems, Map[Asset.Key, Asset.Known]] =
      pictures.known(provider, keys)

    def commit(part: Part, creator: Creator)(using Granted.MediaWrite): Either[Problems, Written] =
      transactor.atomically(publish(part, creator, pictures, displays, imports, categories))

  final class InMemory[S](
      state: SharedState[S],
      pictures: PictureService,
      displays: DisplayService,
      imports: ImportService,
      categories: PictureCategoryService
  ) extends MediaStore:
    def known(provider: Asset.Provider, keys: Vector[Asset.Key]): Either[Problems, Map[Asset.Key, Asset.Known]] =
      pictures.known(provider, keys)

    def commit(part: Part, creator: Creator)(using Granted.MediaWrite): Either[Problems, Written] =
      state.atomically(publish(part, creator, pictures, displays, imports, categories))

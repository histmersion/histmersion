package com.histmersion
package domain.media.covers

import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import domain.media.assets.{
  Asset,
  AssetService,
  Bytes,
  DisplayedPicture,
  DisplayService,
  MediaRole,
  NewFigure,
  PictureService,
  PictureTarget,
  ProviderAsset
}
import util.database.SharedTransactor
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

import scala.caps.SharedCapability

trait CoverService:
  def upload(
      source: Asset.Source,
      provider: Asset.Provider,
      key: Asset.Key,
      bytes: Bytes,
      creator: Creator,
      files: CoverService.Files^
  )(using
      Granted.MediaWrite
  ): Either[Problems, Asset]

object CoverService:
  trait Files extends SharedCapability:
    def prepare(key: Asset.Key, bytes: Bytes): Either[Problems, ProviderAsset]
    def thumbnail(key: Asset.Key, figure: NewFigure): Option[NewFigure]

  enum Problem extends KernelProblem derives CanEqual:
    case Provider, MissingKey, Empty, NotImage
    case Oversized(size: Bytes.Size)
    def outcome: Outcome = Outcome.Usage

  def apply(
      transactions: SharedTransactor,
      assets: AssetService,
      pictures: PictureService,
      displays: DisplayService
  ): CoverService = Implementation(transactions, assets, pictures, displays)

  final class InMemory(
      transactions: SharedTransactor,
      assets: AssetService,
      pictures: PictureService,
      displays: DisplayService
  ) extends CoverService:
    private val service = Implementation(transactions, assets, pictures, displays)
    def upload(
        source: Asset.Source,
        provider: Asset.Provider,
        key: Asset.Key,
        bytes: Bytes,
        creator: Creator,
        files: Files^
    )(using
        Granted.MediaWrite
    ): Either[Problems, Asset] = service.upload(source, provider, key, bytes, creator, files)

  final private class Implementation(
      transactions: SharedTransactor,
      assets: AssetService,
      pictures: PictureService,
      displays: DisplayService
  ) extends CoverService:
    def upload(
        source: Asset.Source,
        provider: Asset.Provider,
        key: Asset.Key,
        bytes: Bytes,
        creator: Creator,
        files: Files^
    )(using
        Granted.MediaWrite
    ): Either[Problems, Asset] =
      for
        _ <- Either.cond(provider == Asset.Provider("calibre"), (), NonEmptyVector.one(Problem.Provider))
        key <- Asset.Key.nonblank(key).toRight(NonEmptyVector.one(Problem.MissingKey))
        picture <- files.prepare(key, bytes)
        current <- assets
          .admitted(Asset.Source.trimmed(source))
          .left
          .map(_.map {
            case Asset.Problem.InvalidSource(_) | Asset.Problem.MissingSource(_) => Asset.Problem.MissingSource(source)
            case other                                                           => other
          })
        prepared = picture.modify(_.thumbnail).setTo(files.thumbnail(key, picture.figure))
        stored <- transactions.atomically {
          for
            known <- pictures.known(picture.provider, Vector(picture.key))
            saved <- pictures.save(
              prepared,
              PictureTarget.Source(current),
              known.get(picture.key).map(_.revision),
              creator
            )
            _ <- displays.setSourcePicture(
              current,
              saved.asset.uid,
              MediaRole.Cover,
              Some(DisplayedPicture.Property("calibre")),
              creator
            )
          yield saved.asset
        }
      yield stored

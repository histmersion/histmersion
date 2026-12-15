package com.histmersion
package domain.media

import domain.kernel.entity.Id
import domain.media.assets.{Asset, DisplayedPicture, PictureTarget}
import domain.media.imports.ImportCheck
import domain.media.links.{AssetLink, MediaReferences}
import kernel.Newtype
import util.identity.{Record, Referable}

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

final case class MediaState(
    assets: Map[Id[Asset], Asset],
    pictures: Vector[DisplayedPicture],
    links: Vector[AssetLink] = Vector.empty,
    lastLink: AssetLink.Number = AssetLink.Number(0L),
    removed: Map[Id[Record], Referable.Removed] = Map.empty,
    checks: Vector[ImportCheck] = Vector.empty,
    generation: MediaState.Generation = MediaState.Generation(0L)
):
  def after(before: MediaState): MediaState =
    if assets == before.assets && pictures == before.pictures then this.modify(_.generation).setTo(before.generation)
    else this.modify(_.generation).setTo(MediaState.Generation.next(before.generation))

  def renaming(from: Asset.Source): MediaReferences.Renamed = MediaReferences.Renamed(
    findings = MediaReferences.Count.of(
      links.count(link =>
        link.prepared.input.target.kind == AssetLink.Kind.Finding && link.prepared.input.target.key.findingOf(Set(from))
      )
    ),
    sources = MediaReferences.Count.of(
      links.count(link =>
        link.prepared.input.target.kind == AssetLink.Kind.Source &&
          link.prepared.input.target.key == AssetLink.Key.lift.carried(from)
      )
    )
  )

  def renamed(from: Asset.Source, to: Asset.Source, at: Asset.Time): MediaState =
    val movedAssets = assets.map { (uid, asset) =>
      val origin = asset.origin match
        case Asset.Origin.Source(key, page, original) if key == from =>
          Asset.Origin.Source(to, page = page, original = original)
        case other @ (Asset.Origin.Source(_, _, _) | Asset.Origin.Provider(_, _, _, _)) => other
      uid -> (if origin == asset.origin then asset
              else
                asset
                  .modify(_.origin)
                  .setTo(origin)
                  .modify(_.revision)
                  .setTo(asset.revision.next)
                  .modify(_.provenance.updated)
                  .setTo(at))
    }
    val movedLinks = links.map { link =>
      val input = link.prepared.input
      val target = input.target.kind match
        case AssetLink.Kind.Source if input.target.key == AssetLink.Key.lift.carried(from) =>
          input.target.modify(_.key).setTo(AssetLink.Key.lift.carried(to))
        case AssetLink.Kind.Finding =>
          input.target.key
            .renamedFinding(from = from, to = to)
            .fold(input.target)(key => input.target.modify(_.key).setTo(key))
        case AssetLink.Kind.Source | AssetLink.Kind.Place | AssetLink.Kind.Event | AssetLink.Kind.Article =>
          input.target
      val updated = input
        .modify(_.source)
        .setTo(if input.source == from then to else input.source)
        .modify(_.target)
        .setTo(target)
      if updated == input then link
      else link.modify(_.prepared.input).setTo(updated).modify(_.prepared.provenance.updated).setTo(at)
    }
    val movedPictures = pictures.map { picture =>
      picture.target match
        case PictureTarget.Source(key) if key == from => picture.modify(_.target).setTo(PictureTarget.Source(to))
        case PictureTarget.Source(_) | PictureTarget.Place(_) | PictureTarget.Event(_) => picture
    }
    this
      .modify(_.assets)
      .setTo(movedAssets)
      .modify(_.links)
      .setTo(movedLinks)
      .modify(_.pictures)
      .setTo(movedPictures)
      .after(this)

  def report(source: Asset.Source, keys: Set[Asset.Source]): MediaReferences.Report = MediaReferences.Report(
    assets = MediaReferences.Count.of(assets.values.count(_.origin.belongsTo(source))),
    owned = MediaReferences.Count.of(links.count(_.prepared.input.source == source)),
    incoming = MediaReferences.Count.of(
      links.count(link => !keys.contains(link.prepared.input.source) && pointsTo(link.prepared.input, keys))
    )
  )

  def deleting(source: Asset.Source, keys: Set[Asset.Source], at: Asset.Time): MediaState =
    val gone = assets.values.filter(_.origin.belongsTo(source)).map(_.uid).toSet
    val goneLinks = links
      .filter(link => keys.contains(link.prepared.input.source) || pointsTo(link.prepared.input, keys))
      .map(_.prepared.uid)
    this
      .modify(_.removed)
      .using(previous =>
        previous ++ gone.map(uid => Id.lift[Record].carried(uid) -> Referable.Removed.lift.carried(at)) ++
          goneLinks.map(uid => Id.lift[Record].carried(uid) -> Referable.Removed.lift.carried(at))
      )
      .modify(_.assets)
      .using(_.filterNot((uid, _) => gone(uid)))
      .modify(_.links)
      .using(_.filterNot(link => keys.contains(link.prepared.input.source) || pointsTo(link.prepared.input, keys)))
      .modify(_.pictures)
      .using(_.filterNot(picture => gone(picture.asset) || picture.target == PictureTarget.Source(source)))
      .after(this)

  private def pointsTo(input: AssetLink.Input, keys: Set[Asset.Source]): Boolean = input.target.kind match
    case AssetLink.Kind.Source  => keys.contains(Asset.Source.lift.carried(input.target.key))
    case AssetLink.Kind.Finding => input.target.key.findingOf(keys)
    case AssetLink.Kind.Place | AssetLink.Kind.Event | AssetLink.Kind.Article => false

object MediaState:
  type Generation = Generation.T
  object Generation extends Newtype[Long, Pure]:
    private[media] def next(before: Generation): Generation = carry(unwrap(before) + 1L)

  def empty: MediaState = MediaState(Map.empty, Vector.empty)

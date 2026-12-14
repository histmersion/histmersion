package com.histmersion
package domain.media.links

import domain.catalogue.places.PictureSite
import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import domain.media.assets.Asset

import hearth.kindlings.optics.syntax.*

final class CatalogueLinkAliases(repository: PictureSite.Repository) extends LinkAliases:
  def source(source: Asset.Source)(using ReadTx): Either[Problems, Asset.Source] = Right(source)

  def target(target: AssetLink.Target)(using ReadTx): Either[Problems, AssetLink.Target] =
    val kind = target.kind match
      case AssetLink.Kind.Place                                                    => Some(PictureSite.Kind.Place)
      case AssetLink.Kind.Event                                                    => Some(PictureSite.Kind.Event)
      case AssetLink.Kind.Finding | AssetLink.Kind.Source | AssetLink.Kind.Article => None
    kind.fold[Either[Problems, AssetLink.Target]](Right(target))(kind =>
      repository
        .canonical(kind, PictureSite.Id.lift.carried(target.key))
        .map(key => target.modify(_.key).setTo(AssetLink.Key.lift.carried(key)))
    )

package com.histmersion
package domain.media.covers

import api.media.covers.CoverOperations
import api.media.pictures.Picture
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.media.assets.{Asset, Bytes, PictureControllers}
import kernel.boundary.json.Uuid

import scala.caps.SharedCapability

final class CoverControllers(covers: CoverService, files: CoverService.Files^, pictures: PictureControllers)
    extends SharedCapability:
  def upload(input: CoverOperations.Upload, creator: Creator)(using Granted.MediaWrite): Either[Problems, Picture] =
    val (source, provider, key, bytes) = input
    covers
      .upload(
        Asset.Source.lift.carried(source),
        provider.map(Asset.Provider.lift.carried(_)).getOrElse(Asset.Provider("calibre")),
        Asset.Key.lift.carried(key),
        Bytes.lift.carried(bytes),
        creator,
        files
      )
      .flatMap(asset => pictures.show(Picture.Reference.lift.carried(Uuid.written(asset.uid))))

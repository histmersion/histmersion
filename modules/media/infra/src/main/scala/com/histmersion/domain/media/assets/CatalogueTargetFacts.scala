package com.histmersion
package domain.media.assets

import domain.catalogue.places.{PictureSite, PictureSiteService}
import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector

final class CatalogueTargetFacts(places: PictureSiteService) extends TargetFacts:
  def current(target: PictureTarget)(using ReadTx): Either[Problems, TargetFacts.Location] =
    val asked = target match
      case PictureTarget.Place(id) => Some(PictureSite.Kind.Place -> PictureSite.Id.lift.carried(id))
      case PictureTarget.Event(id) => Some(PictureSite.Kind.Event -> PictureSite.Id.lift.carried(id))
      case PictureTarget.Source(_) => None
    asked.toRight(NonEmptyVector.one(Asset.Problem.MissingTarget(target))).flatMap { (kind, id) =>
      for
        found <- places.find(kind, id)
        site <- found.toRight(NonEmptyVector.one(Asset.Problem.MissingTarget(target)))
        period <- Asset.Period.from(start = site.period.start, end = site.period.end).left.map(NonEmptyVector.one)
      yield TargetFacts.Location(
        period,
        site.geometry
          .map(geometry =>
            Asset.Geometry
              .stored(Asset.Geometry.Wkb.lift.carried(geometry.encoded), geometry.position, Asset.Geometry.Form.Point)
          )
      )
    }

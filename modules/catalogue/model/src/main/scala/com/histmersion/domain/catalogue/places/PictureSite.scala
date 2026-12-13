package com.histmersion
package domain.catalogue.places

import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class PictureSite(period: Place.Period, geometry: Option[PictureSite.Geometry])

object PictureSite:
  enum Kind derives CanEqual:
    case Place, Event

  type Id = Id.T
  object Id extends Newtype[String, Pure]

  type Geometry = Geometry.T
  object Geometry extends Newtype[String, Pure]

  trait Repository:
    def find(kind: Kind, id: Id)(using ReadTx): Either[Problems, Option[PictureSite]]

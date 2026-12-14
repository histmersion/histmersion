package com.histmersion
package domain.catalogue.places

import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import scala.collection.immutable.ArraySeq

final case class PictureSite(period: Place.Period, geometry: Option[PictureSite.Geometry])

object PictureSite:
  enum Kind derives CanEqual:
    case Place, Event

  type Id = Id.T
  object Id extends Newtype[String, Pure]

  final case class Geometry private[catalogue] (encoded: Geometry.Wkb, position: Option[Place.Point])
  object Geometry:
    type Wkb = Wkb.T
    object Wkb extends Newtype[ArraySeq[Byte], Pure]

  trait Repository:
    def find(kind: Kind, id: Id)(using ReadTx): Either[Problems, Option[PictureSite]]
    def canonical(kind: Kind, id: Id)(using ReadTx): Either[Problems, Id]

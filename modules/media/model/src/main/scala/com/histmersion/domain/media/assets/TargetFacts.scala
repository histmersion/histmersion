package com.histmersion
package domain.media.assets

import domain.kernel.database.ReadTx
import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector

trait TargetFacts:
  def current(target: PictureTarget)(using ReadTx): Either[Problems, TargetFacts.Location]

object TargetFacts:
  final case class Location(period: Asset.Period, geometry: Option[Asset.Geometry])

  trait Memory[S]:
    def current(state: S, target: PictureTarget): Either[Problems, Location]

  final class Known[S](locations: Map[PictureTarget, Location]) extends TargetFacts, Memory[S]:
    def current(target: PictureTarget)(using ReadTx): Either[Problems, Location] = found(target)
    def current(state: S, target: PictureTarget): Either[Problems, Location] = found(target)
    private def found(target: PictureTarget): Either[Problems, Location] =
      locations.get(target).toRight(NonEmptyVector.one(Asset.Problem.MissingTarget(target)))

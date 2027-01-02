package com.histmersion
package server

import domain.kernel.problem.Problems
import domain.media.assets.{AssetService, NewFigure}
import domain.media.covers.CoverService
import util.identity.Ids
import util.nonempty.NonEmptyVector

import java.util.Random

trait TestMediaDefaults extends TestCatalogueDefaults:
  def mediaSite: AssetService.Site = AssetService.Site(clock, Ids(clock, Random(71)), origin)

  def noThumbnails: NewFigure.Thumbnails = new NewFigure.Thumbnails:
    def thumbnail(figure: NewFigure): Either[Problems, NewFigure] =
      Left(NonEmptyVector.one(CoverService.Problem.NotImage))

object TestMediaDefaults extends TestMediaDefaults
